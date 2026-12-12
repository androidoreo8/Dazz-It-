//! The real thing: talks to a USB device through the Linux `usbfs` interface
//! using the file descriptor Kotlin got from `UsbDeviceConnection`.
//! (Android's Java USB API cannot do isochronous transfers, so we do it here.)
//!
//! Safety rules for this file:
//!  * Kotlin owns the fd. We NEVER close it.
//!  * Kotlin claims the interfaces first (forcing Android's audio driver off).
//!  * The kernel writes into our URB memory until a transfer is "reaped", so
//!    the transport reaps (or leaks) everything before its memory is freed.

use std::io;
use std::os::raw::c_void;
use std::thread::sleep;
use std::time::Duration;

use crate::api::ToneMode;
use crate::api::{PlayerError, UsbControlRequest, UsbDacInfo};
use crate::usb::stream::{
    run_stream, Completion, IsoTransport, StreamParams, StreamStats, LATE_COMPLETION_US,
};
use crate::usb::tone::ToneGen;
use crate::usb::{control, descriptors, format};

// ---- ioctl numbers (Linux generic layout: dir<<30 | size<<16 | type<<8 | nr) ----
const fn ioc(dir: u32, nr: u32, size: usize) -> u32 {
    (dir << 30) | ((size as u32) << 16) | ((b'U' as u32) << 8) | nr
}
const READ: u32 = 2;
const WRITE: u32 = 1;

#[repr(C)]
pub struct CtrlTransfer {
    request_type: u8,
    request: u8,
    value: u16,
    index: u16,
    length: u16,
    timeout_ms: u32,
    data: *mut c_void,
}

#[repr(C)]
pub struct SetInterface {
    interface: u32,
    alt_setting: u32,
}

/// `struct usbdevfs_urb` without the trailing iso descriptors.
#[repr(C)]
pub struct Urb {
    kind: u8,
    endpoint: u8,
    status: i32,
    flags: u32,
    buffer: *mut c_void,
    buffer_length: i32,
    actual_length: i32,
    start_frame: i32,
    number_of_packets: i32,
    error_count: i32,
    signr: u32,
    usercontext: *mut c_void,
}

#[repr(C)]
#[derive(Clone, Copy)]
pub struct IsoPacketDesc {
    length: u32,
    actual_length: u32,
    status: u32,
}

pub const USBDEVFS_CONTROL: u32 = ioc(READ | WRITE, 0, std::mem::size_of::<CtrlTransfer>());
pub const USBDEVFS_SETINTERFACE: u32 = ioc(READ, 4, std::mem::size_of::<SetInterface>());
pub const USBDEVFS_SUBMITURB: u32 = ioc(READ, 10, std::mem::size_of::<Urb>());
pub const USBDEVFS_DISCARDURB: u32 = ioc(0, 11, 0);
pub const USBDEVFS_REAPURB: u32 = ioc(WRITE, 12, std::mem::size_of::<*mut c_void>());
pub const USBDEVFS_REAPURBNDELAY: u32 = ioc(WRITE, 13, std::mem::size_of::<*mut c_void>());

const URB_TYPE_ISO: u8 = 0;
const URB_ISO_ASAP: u32 = 0x02;

fn io_err(what: &str, e: io::Error) -> PlayerError {
    PlayerError::UsbHardware {
        msg: format!("{what}: {e}"),
    }
}

fn ioctl<T>(fd: i32, request: u32, arg: *mut T) -> io::Result<i32> {
    loop {
        // SAFETY: caller guarantees `arg` points to the structure `request` expects.
        let r = unsafe { libc::ioctl(fd, request as _, arg) };
        if r >= 0 {
            return Ok(r);
        }
        let e = io::Error::last_os_error();
        if e.kind() != io::ErrorKind::Interrupted {
            return Err(e);
        }
    }
}

/// One control transfer on endpoint 0. Returns bytes transferred.
pub fn control_transfer(
    fd: i32,
    r: &UsbControlRequest,
    data: &mut [u8],
) -> Result<usize, PlayerError> {
    let mut t = CtrlTransfer {
        request_type: r.request_type,
        request: r.request,
        value: r.value,
        index: r.index,
        length: data.len() as u16,
        timeout_ms: 1000,
        data: data.as_mut_ptr() as *mut c_void,
    };
    ioctl(fd, USBDEVFS_CONTROL, &mut t)
        .map(|n| n as usize)
        .map_err(|e| io_err("USB control transfer", e))
}

pub fn set_interface(fd: i32, interface: u8, alt: u8) -> Result<(), PlayerError> {
    let mut s = SetInterface {
        interface: interface as u32,
        alt_setting: alt as u32,
    };
    ioctl(fd, USBDEVFS_SETINTERFACE, &mut s)
        .map(|_| ())
        .map_err(|e| io_err("set interface", e))
}

// ---- the transport ----

/// One report per URB so a burst of eight cannot hide seven corrections.
const FB_URBS: usize = 12;
const FB_PACKETS: usize = 1;

struct Slot {
    /// URB header followed by iso descriptors, as u64 words for alignment.
    urb_mem: Vec<u64>,
    data: Vec<u8>,
    in_flight: bool,
}

struct Feedback {
    endpoint: u8,
    max_packet: u32,
}

pub struct UsbFsTransport {
    fd: i32,
    endpoint: u8,
    out_slots: usize,
    packets_per_urb: usize,
    slots: Vec<Slot>,
    feedback: Option<Feedback>,
}

impl UsbFsTransport {
    /// `feedback` = (endpoint address, max packet size) of the DAC's feedback endpoint, if used.
    pub fn new(
        fd: i32,
        endpoint: u8,
        out_slots: usize,
        packets_per_urb: usize,
        max_packet: u32,
        feedback: Option<(u8, u32)>,
    ) -> Self {
        let max_packets = packets_per_urb.max(FB_PACKETS);
        let words = (std::mem::size_of::<Urb>()
            + max_packets * std::mem::size_of::<IsoPacketDesc>())
        .div_ceil(8);
        let mut slots: Vec<Slot> = (0..out_slots)
            .map(|_| Slot {
                urb_mem: vec![0u64; words],
                data: vec![0u8; packets_per_urb * max_packet as usize],
                in_flight: false,
            })
            .collect();
        if let Some((_, fb_max)) = feedback {
            for _ in 0..FB_URBS {
                slots.push(Slot {
                    urb_mem: vec![0u64; words],
                    data: vec![0u8; FB_PACKETS * fb_max as usize],
                    in_flight: false,
                });
            }
        }
        UsbFsTransport {
            fd,
            endpoint,
            out_slots,
            packets_per_urb,
            slots,
            feedback: feedback.map(|(endpoint, max_packet)| Feedback {
                endpoint,
                max_packet,
            }),
        }
    }

    fn urb_ptr(slot: &mut Slot) -> *mut Urb {
        slot.urb_mem.as_mut_ptr() as *mut Urb
    }

    fn descs(urb: *mut Urb) -> *mut IsoPacketDesc {
        // SAFETY: the descriptors start right after the fixed header inside the same allocation.
        unsafe { (urb as *mut u8).add(std::mem::size_of::<Urb>()) as *mut IsoPacketDesc }
    }

    /// Fill in the URB for `slot` and hand it to the kernel.
    fn arm(&mut self, slot: usize, endpoint: u8, lengths: &[u32]) -> Result<(), PlayerError> {
        let s = self
            .slots
            .get_mut(slot)
            .ok_or_else(|| PlayerError::Output {
                msg: "bad slot".into(),
            })?;
        let total: u32 = lengths.iter().sum();
        if s.in_flight || total as usize > s.data.len() {
            return Err(PlayerError::Output {
                msg: "slot busy or buffer too small".into(),
            });
        }
        let urb = Self::urb_ptr(s);
        // SAFETY: `urb` points into `s.urb_mem`, which is large enough and 8-byte aligned;
        // `s.data` outlives the transfer because the transport reaps before it is dropped.
        unsafe {
            std::ptr::write_bytes(urb as *mut u8, 0, std::mem::size_of::<Urb>());
            (*urb).kind = URB_TYPE_ISO;
            (*urb).endpoint = endpoint;
            (*urb).flags = URB_ISO_ASAP;
            (*urb).buffer = s.data.as_mut_ptr() as *mut c_void;
            (*urb).buffer_length = total as i32;
            (*urb).number_of_packets = lengths.len() as i32;
            (*urb).usercontext = slot as *mut c_void;
            let d = Self::descs(urb);
            for (i, &l) in lengths.iter().enumerate() {
                *d.add(i) = IsoPacketDesc {
                    length: l,
                    actual_length: 0,
                    status: 0,
                };
            }
        }
        ioctl(self.fd, USBDEVFS_SUBMITURB, urb).map_err(|e| io_err("submit transfer", e))?;
        s.in_flight = true;
        Ok(())
    }

    /// Start listening on the feedback endpoint (does nothing if there is none).
    pub fn start_feedback(&mut self) -> Result<(), PlayerError> {
        if let Some(fb) = self.feedback.as_ref().map(|f| (f.endpoint, f.max_packet)) {
            for i in 0..FB_URBS {
                self.arm(self.out_slots + i, fb.0, &[fb.1; FB_PACKETS])?;
            }
        }
        Ok(())
    }

    fn read_feedback(&mut self, slot: usize) -> Option<u32> {
        let s = &mut self.slots[slot];
        let urb = Self::urb_ptr(s);
        // SAFETY: the reaped feedback URB contains one packet descriptor.
        let desc = unsafe { *Self::descs(urb) };
        if desc.status != 0 || desc.actual_length != 4 {
            return None;
        }
        crate::usb::pacing::parse_feedback(&s.data)
    }
}

impl IsoTransport for UsbFsTransport {
    fn submit(&mut self, slot: usize, lengths: &[u32], data: &[u8]) -> Result<(), PlayerError> {
        if slot >= self.out_slots || lengths.is_empty() || lengths.len() > self.packets_per_urb {
            return Err(PlayerError::Output {
                msg: "bad slot or packet count".into(),
            });
        }
        {
            let s = &mut self.slots[slot];
            if lengths.iter().map(|&n| n as usize).sum::<usize>() != data.len()
                || s.in_flight
                || data.len() > s.data.len()
            {
                return Err(PlayerError::Output {
                    msg: "slot busy or buffer too small".into(),
                });
            }
            s.data[..data.len()].copy_from_slice(data);
        }
        self.arm(slot, self.endpoint, lengths)
    }

    fn reap(&mut self) -> Result<Completion, PlayerError> {
        let mut done: *mut Urb = std::ptr::null_mut();
        let start = std::time::Instant::now();
        loop {
            match ioctl(self.fd, USBDEVFS_REAPURBNDELAY, &mut done as *mut *mut Urb) {
                Ok(_) => break,
                Err(e)
                    if e.kind() == io::ErrorKind::WouldBlock && start.elapsed().as_secs() < 1 =>
                {
                    let mut poll = libc::pollfd {
                        fd: self.fd,
                        events: libc::POLLOUT,
                        revents: 0,
                    };
                    // SAFETY: one writable pollfd, bounded wait even on disconnect.
                    unsafe {
                        libc::poll(&mut poll, 1, 50);
                    }
                }
                Err(e) => return Err(io_err("reap transfer", e)),
            }
        }
        if done.is_null() {
            return Err(PlayerError::Output {
                msg: "kernel returned no transfer".into(),
            });
        }
        let slot = self
            .slots
            .iter_mut()
            .position(|s| s.in_flight && Self::urb_ptr(s) == done)
            .ok_or_else(|| PlayerError::Output {
                msg: "Unknown USB completion".into(),
            })?;
        // SAFETY: the pointer matches a live, submitted slot just reaped.
        let (errors, status) = unsafe { ((*done).error_count.max(0) as u32, (*done).status) };
        self.slots[slot].in_flight = false;

        if slot >= self.out_slots {
            // a feedback transfer: read it, then listen again
            let q16 = if status == 0 {
                self.read_feedback(slot)
            } else {
                None
            };
            if let Some(fb) = self.feedback.as_ref().map(|f| (f.endpoint, f.max_packet)) {
                self.arm(slot, fb.0, &[fb.1; FB_PACKETS])?;
            }
            return Ok(Completion::Feedback { q16 });
        }
        if status != 0 {
            return Err(PlayerError::UsbHardware {
                msg: format!("transfer failed with status {status}"),
            });
        }
        Ok(Completion::Data {
            slot,
            packet_errors: errors,
        })
    }
}

impl Drop for UsbFsTransport {
    fn drop(&mut self) {
        // The kernel may still write into our memory: cancel and collect everything.
        for s in self.slots.iter_mut().filter(|s| s.in_flight) {
            let urb = Self::urb_ptr(s);
            let _ = ioctl(self.fd, USBDEVFS_DISCARDURB, urb);
        }
        for _ in 0..200 {
            if self.slots.iter().all(|s| !s.in_flight) {
                return;
            }
            let mut done: *mut Urb = std::ptr::null_mut();
            match ioctl(self.fd, USBDEVFS_REAPURBNDELAY, &mut done as *mut *mut Urb) {
                Ok(_) if !done.is_null() => {
                    for s in &mut self.slots {
                        if Self::urb_ptr(s) == done {
                            s.in_flight = false;
                            break;
                        }
                    }
                }
                _ => sleep(Duration::from_millis(5)),
            }
        }
        if self.slots.iter().any(|s| s.in_flight) {
            // Could not get them back. Leaking is safer than freeing memory the kernel may write to.
            for s in self.slots.drain(..) {
                std::mem::forget(s);
            }
        }
    }
}

fn finish_stream(
    result: Result<StreamStats, PlayerError>,
    stop: impl FnOnce() -> Result<(), PlayerError>,
    collect: impl FnOnce(),
) -> Result<(StreamStats, u128), PlayerError> {
    let start = std::time::Instant::now();
    // On error OUT transfers may still be active. Cancel before changing alt.
    let (back, elapsed) = if result.is_ok() {
        let back = stop();
        let elapsed = start.elapsed().as_micros();
        collect();
        (back, elapsed)
    } else {
        collect();
        (stop(), start.elapsed().as_micros())
    };
    back?;
    Ok((result?, elapsed))
}

// ---- the test tone ----

/// Play a short, quiet test tone on the claimed DAC. Blocking: run on a background thread.
/// `use_feedback` = follow the DAC's own timing feedback (recommended); false sends at the
/// exact nominal rate and is only for diagnosing problems.
/// Returns a human-readable report.
pub fn play_test_tone(
    fd: i32,
    raw_descriptors: &[u8],
    rate: u32,
    bits: u8,
    seconds: u8,
    use_feedback: bool,
    mode: ToneMode,
) -> Result<String, PlayerError> {
    let seconds = seconds.clamp(1, 10);
    let tone = ToneGen::new(rate, bits, seconds as u32);
    let mut gen = match mode {
        ToneMode::Paired => tone.paired(),
        ToneMode::Hardware | ToneMode::DeepQueue => tone,
        _ => tone.quieter(),
    };
    play_source(
        fd,
        raw_descriptors,
        rate,
        bits,
        use_feedback,
        Some((mode, seconds)),
        &mut gen,
    )
}

/// None selects the stricter hardware volume policy for full-scale music.
pub(super) fn play_source(
    fd: i32,
    raw_descriptors: &[u8],
    rate: u32,
    bits: u8,
    use_feedback: bool,
    test: Option<(ToneMode, u8)>,
    source: &mut dyn crate::usb::stream::StereoSource,
) -> Result<String, PlayerError> {
    let info: UsbDacInfo = descriptors::parse(raw_descriptors)?;
    let (mode, seconds) = test.unwrap_or((ToneMode::DeepQueue, 0));
    let alt = format::select_pcm_alt(&info, bits, 2)
        .ok_or_else(|| PlayerError::Output {
            msg: format!("no {bits}-bit stereo PCM format on this DAC"),
        })?
        .clone();
    let paired = mode == ToneMode::Paired;
    let hardware = paired || matches!(mode, ToneMode::Hardware | ToneMode::DeepQueue);
    let started = std::time::Instant::now();

    let mut report = String::new();
    if test.is_some() {
        report.push_str(&format!(
        "build: {}\nformat: {} Hz, {}-bit samples in {}-byte slots (alt {}), tone {} s at {} dBFS, mode {mode:?}\n",
        if cfg!(debug_assertions) { "debug (slow)" } else { "release" },
        rate,
        bits,
        alt.subslot_bytes,
        alt.alt_setting,
        seconds, if hardware {-30}else{-36}
    ));
    } else {
        if raw_descriptors.get(8..12) != Some(&[0x02, 0x33, 0x25, 0x43][..])
            || alt.interval != 1
            || alt.feedback_endpoint != Some(0x83)
            || alt.feedback_max_packet != 4
            || alt.endpoint_address != 7
            || alt.subslot_bytes != bits / 8
            || alt.bit_resolution != bits
        {
            return Err(PlayerError::UsbHardware {
                msg: "Direct music requires the tested TP65 PCM endpoints".into(),
            });
        }
        report.push_str(&format!(
            "Direct TP65 · {rate} Hz · {bits}-bit stereo · alt {} · hardware ceiling −36 dB\n",
            alt.alt_setting
        ));
    }
    if !matches!(bits, 16 | 24 | 32)
        || !control::STANDARD_RATES.contains(&rate)
        || !(2..=4).contains(&alt.subslot_bytes)
    {
        return Err(PlayerError::Output {
            msg: "Invalid USB format".into(),
        });
    }
    let read_clock = || {
        let mut b = [0; 4];
        let n = control_transfer(fd, &control::get_current_rate_request(&info)?, &mut b)?;
        control::parse_current_rate(&b[..n])
    };
    let original = read_clock()?;
    let mut play = || {
        // 1. ask the clock for this rate, then read it back
        let (req, payload) = control::set_rate_request(&info, rate)?;
        let mut buf = payload;
        control_transfer(fd, &req, &mut buf)?;
        sleep(Duration::from_millis(100));
        let now = read_clock()?;
        report.push_str(&format!("clock now reports {now} Hz\n"));
        if now != rate {
            return Err(PlayerError::UsbHardware {
                msg: format!("DAC refused {rate} Hz (it reports {now} Hz)\n{report}"),
            });
        }

        // Allocate before enabling the streaming interface.
        let params = StreamParams {
            rate,
            channels: 2,
            slot_bytes: alt.subslot_bytes,
            slots: if mode == ToneMode::DeepQueue { 32 } else { 12 },
            packets_per_urb: 8,
            max_packet: alt.max_packet_size as u32,
        };
        let fb = if use_feedback {
            alt.feedback_endpoint
                .map(|ep| (ep, alt.feedback_max_packet as u32))
        } else {
            None
        };
        report.push_str(&format!(
            "pacing: {}\n",
            match fb {
                Some((ep, _)) => format!("following the DAC's feedback endpoint 0x{ep:02x}"),
                None if use_feedback =>
                    "feedback requested but this DAC format has none".to_string(),
                None => "exact nominal rate, feedback OFF (diagnostic)".to_string(),
            }
        ));
        let mut transport = UsbFsTransport::new(
            fd,
            alt.endpoint_address,
            params.slots,
            params.packets_per_urb,
            params.max_packet,
            fb,
        );
        // Prime immediately. The generator already starts with 100 ms of zeros.
        set_interface(fd, alt.interface_number, alt.alt_setting)?;
        let stream_start = started.elapsed().as_millis();
        let gain = if test.is_none() {
            super::volume::verify_music(&info, |req, b| control_transfer(fd, req, b))
        } else {
            Ok(())
        };
        let result = gain
            .and_then(|_| transport.start_feedback())
            .and_then(|_| run_stream(&mut transport, &params, source));
        // OUT is fully reaped on success. Stop streaming immediately, before
        // spending time cancelling feedback. Keep all URB storage alive.
        let stream_end = started.elapsed().as_millis();
        let (stats, stop_us) = finish_stream(
            result,
            || set_interface(fd, alt.interface_number, 0),
            || drop(transport),
        )?;
        report.push_str(&format!(
            "Stream stop: {stop_us} us to alt zero, then USB cleanup\n"
        ));

        report.push_str(&format!(
            "sent {} frames in {} transfers ({} bytes), packet errors: {}\n",
            stats.frames_sent, stats.urbs_completed, stats.bytes_sent, stats.packet_errors
        ));
        report.push_str(&format!(
            "timing: longest wait between completions {:.1} ms, completions later than {} ms: {}\n",
            stats.max_gap_us as f64 / 1000.0,
            LATE_COMPLETION_US / 1000,
            stats.late_completions
        ));
        let implied = |q: u32| q as f64 / 65536.0 * 8000.0;
        match (stats.feedback_min, stats.feedback_max, stats.feedback_last) {
            (Some(lo), Some(hi), Some(last)) => report.push_str(&format!(
            "feedback: {} values, implied rate {:.1} to {:.1} Hz (last {:.1} Hz; wanted {} Hz)\n",
            stats.feedback_count,
            implied(lo),
            implied(hi),
            implied(last),
            rate
        )),
            _ => report.push_str("feedback: no values received\n"),
        }
        report.push_str(&format!(
            "Feedback rejected: {}, divided by eight: {}; queue {} x 1 ms\n",
            stats.rejected, stats.scaled, params.slots
        ));
        report.push_str(&format!("Raw Q16 min/max {:?}/{:?}, missing {}, accepted beyond 1% {}, gaps >= queue duration {}\n",stats.raw_min,stats.raw_max,stats.missing,stats.outside_one_percent,stats.queue_gaps));
        if paired {
            report.push_str(&format!("Pair: two {seconds}s tones, 2s silence after each. Stream start +{stream_start} ms, last OUT +{stream_end} ms\n"));
        }
        Ok(report)
    };
    // Keep the test attenuation active across the clock switch and settling time.
    super::volume::with_volume(
        &info,
        test.map(|(mode, _)| mode),
        |r, b| control_transfer(fd, r, b),
        || {
            let mut result = play();
            if paired {
                if let Ok(s) = &mut result {
                    sleep(Duration::from_secs(2));
                    s.push_str(&format!(
                        "Clock check +{} ms, change required: {}\n",
                        started.elapsed().as_millis(),
                        original != rate
                    ));
                }
            }
            if original != rate {
                let restore = || -> Result<(), PlayerError> {
                    let (req, mut payload) = control::set_rate_request(&info, original)?;
                    control_transfer(fd, &req, &mut payload)?;
                    sleep(Duration::from_millis(100));
                    if read_clock()? != original {
                        return Err(PlayerError::UsbHardware {
                            msg: "Clock restoration mismatch".into(),
                        });
                    }
                    Ok(())
                };
                if let Err(e) = restore() {
                    return Err(PlayerError::UsbHardware {
                        msg: format!("Clock restore failed: {e}; stream result: {result:?}"),
                    });
                }
            }
            if paired {
                if let Ok(s) = &mut result {
                    sleep(Duration::from_secs(2));
                    s.push_str(&format!(
                        "Gain handback +{} ms\n",
                        started.elapsed().as_millis()
                    ));
                }
            }
            result.map(|s| {
                format!("{s}Previous clock: {original} Hz, verified before gain handback\n")
            })
        },
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn shutdown_orders_cleanup_and_always_attempts_both_steps() {
        for stream_ok in [true, false] {
            for stop_ok in [true, false] {
                let order = std::cell::RefCell::new(Vec::new());
                let failed = || PlayerError::UsbHardware {
                    msg: "fixture".into(),
                };
                let result = finish_stream(
                    if stream_ok {
                        Ok(StreamStats::default())
                    } else {
                        Err(failed())
                    },
                    || {
                        order.borrow_mut().push("stop");
                        if stop_ok {
                            Ok(())
                        } else {
                            Err(failed())
                        }
                    },
                    || order.borrow_mut().push("collect"),
                );
                assert_eq!(result.is_ok(), stream_ok && stop_ok);
                assert_eq!(
                    order.into_inner(),
                    if stream_ok {
                        ["stop", "collect"]
                    } else {
                        ["collect", "stop"]
                    }
                );
            }
        }
    }

    // Known-good values from the Linux kernel / libusb for 64-bit systems.
    #[cfg(target_pointer_width = "64")]
    #[test]
    fn ioctl_numbers_and_struct_sizes_match_the_kernel() {
        assert_eq!(std::mem::size_of::<Urb>(), 56);
        assert_eq!(std::mem::size_of::<CtrlTransfer>(), 24);
        assert_eq!(std::mem::size_of::<SetInterface>(), 8);
        assert_eq!(std::mem::size_of::<IsoPacketDesc>(), 12);
        assert_eq!(USBDEVFS_CONTROL, 0xC018_5500);
        assert_eq!(USBDEVFS_SETINTERFACE, 0x8008_5504);
        assert_eq!(USBDEVFS_SUBMITURB, 0x8038_550A);
        assert_eq!(USBDEVFS_DISCARDURB, 0x0000_550B);
        assert_eq!(USBDEVFS_REAPURB, 0x4008_550C);
        assert_eq!(USBDEVFS_REAPURBNDELAY, 0x4008_550D);
    }

    #[cfg(target_pointer_width = "64")]
    #[test]
    fn urb_field_offsets_match_the_kernel_header() {
        use std::mem::offset_of;
        assert_eq!(offset_of!(Urb, endpoint), 1);
        assert_eq!(offset_of!(Urb, status), 4);
        assert_eq!(offset_of!(Urb, flags), 8);
        assert_eq!(offset_of!(Urb, buffer), 16);
        assert_eq!(offset_of!(Urb, buffer_length), 24);
        assert_eq!(offset_of!(Urb, number_of_packets), 36);
        assert_eq!(offset_of!(Urb, error_count), 40);
        assert_eq!(offset_of!(Urb, usercontext), 48);
    }

    #[test]
    fn a_bad_fd_gives_errors_not_crashes() {
        let mut buf = [0u8; 4];
        let r = UsbControlRequest {
            request_type: 0xA1,
            request: 1,
            value: 0x100,
            index: 0x101,
            length: 4,
        };
        assert!(control_transfer(-1, &r, &mut buf).is_err());
        assert!(set_interface(-1, 2, 1).is_err());
        let mut t = UsbFsTransport::new(-1, 7, 2, 8, 776, Some((0x83, 4)));
        assert!(t.submit(0, &[96], &[0u8; 96]).is_err());
        assert!(t.reap().is_err());
    }
}
