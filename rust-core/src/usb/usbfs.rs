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
use std::sync::Arc;
use std::thread::{sleep, JoinHandle};
use std::time::Duration;

use crate::api::{PlayerError, UsbControlRequest, UsbDacInfo};
use crate::usb::stream::{
    run_stream, Completion, IsoTransport, SharedPcmRingBuffer, SharedPcmRingConsumer, StreamParams,
    StreamStats, LATE_COMPLETION_US,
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

/// How the DAC's feedback endpoint is polled: a few transfers of several 4-byte packets.
const FB_URBS: usize = 4;
const FB_PACKETS: usize = 8;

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

    /// Read the feedback values out of a finished feedback transfer: the last non-zero one.
    fn read_feedback(&mut self, slot: usize) -> Option<u32> {
        let max_packet = self.feedback.as_ref()?.max_packet as usize;
        let s = &mut self.slots[slot];
        let urb = Self::urb_ptr(s);
        let d = Self::descs(urb);
        let mut last = None;
        for i in 0..FB_PACKETS {
            // SAFETY: the kernel filled the first FB_PACKETS descriptors of this URB.
            let desc = unsafe { *d.add(i) };
            let at = i * max_packet;
            if desc.actual_length >= 4 && at + 4 <= s.data.len() {
                let v = u32::from_le_bytes([
                    s.data[at],
                    s.data[at + 1],
                    s.data[at + 2],
                    s.data[at + 3],
                ]);
                if v != 0 {
                    last = Some(v);
                }
            }
        }
        last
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
            if s.in_flight || data.len() > s.data.len() {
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
        ioctl(self.fd, USBDEVFS_REAPURB, &mut done as *mut *mut Urb)
            .map_err(|e| io_err("reap transfer", e))?;
        if done.is_null() {
            return Err(PlayerError::Output {
                msg: "kernel returned no transfer".into(),
            });
        }
        // SAFETY: the kernel hands back a pointer to one of our submitted URBs.
        let (slot, errors, status) = unsafe {
            (
                (*done).usercontext as usize,
                (*done).error_count.max(0) as u32,
                (*done).status,
            )
        };
        if slot >= self.slots.len() {
            return Err(PlayerError::Output {
                msg: "kernel returned an unknown transfer".into(),
            });
        }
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
                    // SAFETY: pointer comes from the kernel for one of our URBs.
                    let slot = unsafe { (*done).usercontext as usize };
                    if let Some(s) = self.slots.get_mut(slot) {
                        s.in_flight = false;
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
) -> Result<String, PlayerError> {
    let info: UsbDacInfo = descriptors::parse(raw_descriptors)?;
    let alt = format::select_pcm_alt(&info, bits, 2)
        .ok_or_else(|| PlayerError::Output {
            msg: format!("no {bits}-bit stereo PCM format on this DAC"),
        })?
        .clone();
    let seconds = seconds.clamp(1, 10);
    let mut report = String::new();
    report.push_str(&format!(
        "build: {}\nformat: {} Hz, {}-bit samples in {}-byte slots (alt {}), tone {} s at -30 dBFS\n",
        if cfg!(debug_assertions) { "debug (slow)" } else { "release" },
        rate,
        bits,
        alt.subslot_bytes,
        alt.alt_setting,
        seconds
    ));

    // 1. ask the clock for this rate, then read it back
    let (req, payload) = control::set_rate_request(&info, rate)?;
    let mut buf = payload;
    control_transfer(fd, &req, &mut buf)?;
    sleep(Duration::from_millis(100));
    let mut cur = [0u8; 4];
    control_transfer(fd, &control::get_current_rate_request(&info)?, &mut cur)?;
    let now = control::parse_current_rate(&cur)?;
    report.push_str(&format!("clock now reports {now} Hz\n"));
    if now != rate {
        return Err(PlayerError::UsbHardware {
            msg: format!("DAC refused {rate} Hz (it reports {now} Hz)\n{report}"),
        });
    }

    // 2. switch the streaming interface to the chosen format
    set_interface(fd, alt.interface_number, alt.alt_setting)?;
    sleep(Duration::from_millis(50));

    // 3. stream (48 transfers of 1 ms = 48 ms of cushion against scheduling hiccups)
    let params = StreamParams {
        rate,
        channels: 2,
        slot_bytes: alt.subslot_bytes,
        slots: 48,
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
            None if use_feedback => "feedback requested but this DAC format has none".to_string(),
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
    let mut gen = ToneGen::new(rate, bits, seconds as u32);
    let result = transport
        .start_feedback()
        .and_then(|_| run_stream(&mut transport, &params, &mut gen));
    drop(transport); // collects any outstanding transfers

    // 4. back to the silent (zero-bandwidth) setting, whatever happened
    let back = set_interface(fd, alt.interface_number, 0);

    let stats: StreamStats = result?;
    back?;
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
    Ok(report)
}

pub struct UsbPcmStreamHandle {
    ring: Arc<SharedPcmRingBuffer>,
    worker: Option<JoinHandle<Result<StreamStats, PlayerError>>>,
}

impl UsbPcmStreamHandle {
    pub(crate) fn finished(&self) -> bool {
        self.worker.as_ref().is_none_or(|w| w.is_finished())
    }
    pub fn push_pcm_i32(&self, interleaved_msb_i32: &[i32]) -> usize {
        self.ring.push_interleaved(interleaved_msb_i32)
    }

    pub fn mark_eof(&self) {
        self.ring.mark_eof();
    }

    pub fn stop(&self) {
        self.ring.stop();
    }

    pub fn buffered_ms(&self) -> u32 {
        self.ring.buffered_ms()
    }

    pub fn underruns(&self) -> u32 {
        self.ring.underruns()
    }

    pub fn finish(mut self) -> Result<(StreamStats, u32), PlayerError> {
        self.ring.mark_eof();
        let stats = match self.worker.take() {
            Some(handle) => handle.join().map_err(|_| PlayerError::Output {
                msg: "USB PCM stream thread panicked".into(),
            })??,
            None => StreamStats::default(),
        };
        Ok((stats, self.ring.underruns()))
    }
}

/// Start a dedicated live PCM USB isochronous stream on the claimed DAC.
pub fn start_pcm_stream(
    fd: i32,
    raw_descriptors: &[u8],
    rate: u32,
    bits: u8,
    channels: u8,
    use_feedback: bool,
) -> Result<UsbPcmStreamHandle, PlayerError> {
    let info: UsbDacInfo = descriptors::parse(raw_descriptors)?;
    let alt = format::select_pcm_alt(&info, bits, channels)
        .ok_or_else(|| PlayerError::Output {
            msg: format!("no {bits}-bit {channels}ch PCM format on this DAC"),
        })?
        .clone();

    start_alt(fd, &info, &alt, rate, use_feedback, false)
}

pub(crate) fn start_alt(
    fd: i32,
    info: &UsbDacInfo,
    alt: &crate::api::UsbAudioAltSetting,
    rate: u32,
    use_feedback: bool,
    dsd: bool,
) -> Result<UsbPcmStreamHandle, PlayerError> {
    let channels = alt.channels;
    if info.clock_rate_writable {
        let (req, mut payload) = control::set_rate_request(info, rate)?;
        if control_transfer(fd, &req, &mut payload)? != 4 {
            return Err(PlayerError::UsbHardware {
                msg: "Short clock write".into(),
            });
        }
        sleep(Duration::from_millis(60));
    }
    let mut cur = [0u8; 4];
    if control_transfer(fd, &control::get_current_rate_request(info)?, &mut cur)? != 4 {
        return Err(PlayerError::UsbHardware {
            msg: "Short clock read".into(),
        });
    }
    let actual_rate = control::parse_current_rate(&cur)?;
    if actual_rate != rate {
        return Err(PlayerError::UsbHardware {
            msg: format!("DAC refused {rate} Hz clock lock (reported {actual_rate} Hz)"),
        });
    }

    set_interface(fd, alt.interface_number, alt.alt_setting)?;
    sleep(Duration::from_millis(25));

    let ring_capacity_frames = if dsd {
        rate as usize / 8
    } else {
        (rate as usize).max(44_100)
    };
    let ring = SharedPcmRingBuffer::new(channels, rate, ring_capacity_frames);
    let ring_for_thread = Arc::clone(&ring);

    let params = StreamParams {
        rate,
        channels,
        slot_bytes: alt.subslot_bytes,
        slots: 48,
        packets_per_urb: 8,
        max_packet: alt.max_packet_size as u32,
    };
    let fb = if use_feedback {
        alt.feedback_endpoint
            .map(|ep| (ep, alt.feedback_max_packet as u32))
    } else {
        None
    };
    let iface_num = alt.interface_number;
    let endpoint_addr = alt.endpoint_address;

    let worker = std::thread::Builder::new()
        .name("dazzit-usbfs-pcm".into())
        .spawn(move || {
            // Initial submission queues 48 ms before the first completion.
            let cushion_frames = if dsd {
                params.rate as usize / 10
            } else {
                (params.rate as usize / 40).max(512)
            };
            ring_for_thread.wait_for_cushion(cushion_frames, Duration::from_millis(180));
            let mut consumer = SharedPcmRingConsumer::new(Arc::clone(&ring_for_thread));
            consumer.stop_on_underrun = dsd;
            let mut transport = UsbFsTransport::new(
                fd,
                endpoint_addr,
                params.slots,
                params.packets_per_urb,
                params.max_packet,
                fb,
            );
            let res = transport
                .start_feedback()
                .and_then(|_| run_stream(&mut transport, &params, &mut consumer));
            drop(transport);
            let back = set_interface(fd, iface_num, 0);
            let stats = res?;
            back?;
            Ok(stats)
        })
        .map_err(|e| PlayerError::Output {
            msg: format!("failed to spawn USB PCM stream thread: {e}"),
        })?;

    Ok(UsbPcmStreamHandle {
        ring,
        worker: Some(worker),
    })
}

/// Apply UAC2 hardware volume (dB) across the DAC's exposed feature-unit channels.
pub fn set_hardware_volume(
    fd: i32,
    raw_descriptors: &[u8],
    gain_db: f32,
) -> Result<(), PlayerError> {
    let info: UsbDacInfo = descriptors::parse(raw_descriptors)?;
    let reqs = control::set_volume_db_requests(&info, gain_db)?;
    for (req, mut payload) in reqs {
        control_transfer(fd, &req, &mut payload)?;
    }
    Ok(())
}

/// Toggle UAC2 hardware mute across the DAC's feature-unit channels.
pub fn set_hardware_mute(fd: i32, raw_descriptors: &[u8], muted: bool) -> Result<(), PlayerError> {
    let info: UsbDacInfo = descriptors::parse(raw_descriptors)?;
    let reqs = control::set_mute_requests(&info, muted)?;
    for (req, mut payload) in reqs {
        control_transfer(fd, &req, &mut payload)?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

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
