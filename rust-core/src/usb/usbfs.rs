//! The real thing: talks to a USB device through the Linux `usbfs` interface
//! using the file descriptor Kotlin got from `UsbDeviceConnection`.
//! (Android's Java USB API cannot do isochronous transfers, so we do it here.)
//!
//! Safety rules for this file:
//!  * Kotlin owns the fd. Live workers own a duplicate, never the original.
//!  * Kotlin claims the interfaces first (forcing Android's audio driver off).
//!  * The kernel writes into our URB memory until a transfer is "reaped", so
//!    the transport reaps (or leaks) everything before its memory is freed.

use std::fs::File;
use std::io;
use std::os::fd::{AsRawFd, FromRawFd, OwnedFd};
use std::os::raw::c_void;
use std::os::unix::fs::MetadataExt;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::thread::{sleep, JoinHandle};
use std::time::{Duration, Instant};

use crate::api::{PlayerError, UsbControlRequest, UsbDacInfo};
use crate::usb::stream::{
    run_stream, Completion, IsoTransport, PcmFrameSource, SharedPcmRingBuffer,
    SharedPcmRingConsumer, StreamParams, StreamStats, LATE_COMPLETION_US,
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

#[repr(C)]
pub struct UsbDevFsIoctl {
    ifno: i32,
    ioctl_code: i32,
    data: *mut c_void,
}

pub const USBDEVFS_CONTROL: u32 = ioc(READ | WRITE, 0, std::mem::size_of::<CtrlTransfer>());
pub const USBDEVFS_SETINTERFACE: u32 = ioc(READ, 4, std::mem::size_of::<SetInterface>());
pub const USBDEVFS_SUBMITURB: u32 = ioc(READ, 10, std::mem::size_of::<Urb>());
pub const USBDEVFS_DISCARDURB: u32 = ioc(0, 11, 0);
pub const USBDEVFS_REAPURBNDELAY: u32 = ioc(WRITE, 13, std::mem::size_of::<*mut c_void>());
pub const USBDEVFS_IOCTL: u32 = ioc(READ | WRITE, 18, std::mem::size_of::<UsbDevFsIoctl>());
pub const USBDEVFS_CONNECT: u32 = ioc(0, 23, 0);

const URB_TYPE_ISO: u8 = 0;
const URB_ISO_ASAP: u32 = 0x02;

fn io_err(what: &str, e: io::Error) -> PlayerError {
    PlayerError::UsbHardware {
        msg: format!("{what}: {e}"),
    }
}

fn duplicate_connection(fd: i32) -> Result<OwnedFd, PlayerError> {
    // SAFETY: F_DUPFD_CLOEXEC takes an integer minimum fd and returns a new fd.
    let copy = unsafe { libc::fcntl(fd, libc::F_DUPFD_CLOEXEC, 0) };
    if copy < 0 {
        return Err(io_err(
            "duplicate USB connection",
            io::Error::last_os_error(),
        ));
    }
    // SAFETY: this is the only owner of the successful duplicate.
    Ok(unsafe { OwnedFd::from_raw_fd(copy) })
}

// A late SETINTERFACE on a duplicated descriptor still affects the same
// device. Exclude another stream on that usbfs node until cleanup really
// exits, even when its caller has timed out. Never hold a lock across I/O.
static STREAMING_DEVICES: Mutex<Vec<(u64, u64)>> = Mutex::new(Vec::new());

struct StreamConnection {
    file: File,
    node: (u64, u64),
}

impl StreamConnection {
    fn acquire(fd: i32) -> Result<Self, PlayerError> {
        let file = File::from(duplicate_connection(fd)?);
        let metadata = file
            .metadata()
            .map_err(|e| io_err("identify USB connection", e))?;
        let node = (metadata.dev(), metadata.ino());
        let mut devices = STREAMING_DEVICES.lock().unwrap();
        if devices.contains(&node) {
            return Err(PlayerError::UsbHardware {
                msg: "USB device still streaming or stopping".into(),
            });
        }
        devices.push(node);
        Ok(Self { file, node })
    }

    fn fd(&self) -> i32 {
        self.file.as_raw_fd()
    }
}

impl Drop for StreamConnection {
    fn drop(&mut self) {
        STREAMING_DEVICES
            .lock()
            .unwrap()
            .retain(|node| *node != self.node);
    }
}

fn ioctl_once<T>(fd: i32, request: u32, arg: *mut T) -> io::Result<i32> {
    // SAFETY: caller guarantees `arg` points to the structure `request` expects.
    let r = unsafe { libc::ioctl(fd, request as _, arg) };
    if r < 0 {
        Err(io::Error::last_os_error())
    } else {
        Ok(r)
    }
}

fn ioctl<T>(fd: i32, request: u32, arg: *mut T) -> io::Result<i32> {
    loop {
        match ioctl_once(fd, request, arg) {
            Err(e) if e.kind() == io::ErrorKind::Interrupted => continue,
            result => return result,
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

/// Ask Linux usbfs to rebind the kernel driver (e.g. `snd-usb-audio`) after releasing an interface.
/// Best-effort: returns `false` if the device is gone, already bound, or the kernel refuses.
pub fn reattach_kernel_driver(fd: i32, interface: u8) -> bool {
    if fd < 0 {
        return false;
    }
    let mut cmd = UsbDevFsIoctl {
        ifno: i32::from(interface),
        ioctl_code: USBDEVFS_CONNECT as i32,
        data: std::ptr::null_mut(),
    };
    ioctl(fd, USBDEVFS_IOCTL, &mut cmd).is_ok()
}

// ---- the transport ----

/// How the DAC's feedback endpoint is polled: a few transfers of several 4-byte packets.
const FB_URBS: usize = 4;
const FB_PACKETS: usize = 8;
const CANCEL_TIMEOUT: Duration = Duration::from_millis(100);

// usbfs signals POLLOUT for completed requests, including feedback IN.
fn completion_ready(fd: i32, timeout: Duration) -> io::Result<bool> {
    if fd < 0 {
        return Err(io::Error::from_raw_os_error(libc::EBADF));
    }
    let mut pfd = libc::pollfd {
        fd,
        events: libc::POLLOUT,
        revents: 0,
    };
    let ms = timeout.as_millis().min(i32::MAX as u128) as i32;
    // SAFETY: pfd is one writable pollfd, live for the duration of the call.
    if unsafe { libc::poll(&mut pfd, 1, ms) } < 0 {
        let e = io::Error::last_os_error();
        return if e.kind() == io::ErrorKind::Interrupted {
            Ok(false)
        } else {
            Err(e)
        };
    }
    if pfd.revents & (libc::POLLHUP | libc::POLLERR | libc::POLLNVAL) != 0 {
        return Err(io::Error::from_raw_os_error(libc::ENODEV));
    }
    Ok(pfd.revents & libc::POLLOUT != 0)
}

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
            if desc.status == 0
                && desc.actual_length == 4
                && max_packet >= 4
                && at + 4 <= s.data.len()
            {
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

    // Reap never waits, even if readiness was stale. Match by allocation
    // address before reading anything: a late completion from an earlier
    // stream on the same connection could have the same slot number.
    fn try_reap(&mut self) -> io::Result<Option<usize>> {
        let mut done: *mut Urb = std::ptr::null_mut();
        match ioctl_once(self.fd, USBDEVFS_REAPURBNDELAY, &mut done) {
            Ok(_) => self.retire(done).map(Some),
            Err(e)
                if matches!(
                    e.kind(),
                    io::ErrorKind::WouldBlock | io::ErrorKind::Interrupted
                ) =>
            {
                Ok(None)
            }
            Err(e) => Err(e),
        }
    }

    fn retire(&mut self, done: *mut Urb) -> io::Result<usize> {
        let slot = self
            .slots
            .iter()
            .position(|s| s.in_flight && std::ptr::eq(s.urb_mem.as_ptr().cast::<Urb>(), done))
            .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidData, "unknown USB transfer"))?;
        self.slots[slot].in_flight = false;
        Ok(slot)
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

    fn reap(&mut self, timeout: Duration) -> Result<Option<Completion>, PlayerError> {
        if !completion_ready(self.fd, timeout).map_err(|e| io_err("poll USB transfer", e))? {
            return Ok(None);
        }
        let Some(slot) = self.try_reap().map_err(|e| io_err("reap transfer", e))? else {
            return Ok(None);
        };
        let done = Self::urb_ptr(&mut self.slots[slot]);
        // SAFETY: try_reap validated and retired this slot. It is ours again.
        let (errors, status) = unsafe { ((*done).error_count.max(0) as u32, (*done).status) };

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
            return Ok(Some(Completion::Feedback { q16 }));
        }
        if status != 0 {
            return Err(PlayerError::UsbHardware {
                msg: format!("transfer failed with status {status}"),
            });
        }
        Ok(Some(Completion::Data {
            slot,
            packet_errors: errors,
        }))
    }
}

impl UsbFsTransport {
    fn cancel(&mut self) {
        for s in self.slots.iter_mut().filter(|s| s.in_flight) {
            let _ = ioctl(self.fd, USBDEVFS_DISCARDURB, Self::urb_ptr(s));
        }
    }

    // Always reap even after POLLHUP. usbfs returns ENODEV from the
    // nonblocking reap only once the disconnected completion queue is empty.
    fn collect(&mut self, budget: Duration) -> bool {
        let deadline = Instant::now() + budget;
        while self.slots.iter().any(|s| s.in_flight) {
            if Instant::now() >= deadline {
                return false;
            }
            match self.try_reap() {
                Ok(Some(_)) => {}
                Ok(None) => sleep(Duration::from_millis(1)),
                Err(e) if e.raw_os_error() == Some(libc::ENODEV) => {
                    self.slots.clear();
                    break;
                }
                Err(e) if e.kind() == io::ErrorKind::InvalidData => continue,
                Err(_) => return false,
            }
        }
        true
    }

    fn shutdown(mut self, connection: StreamConnection) -> Result<StreamConnection, PlayerError> {
        self.cancel();
        if self.collect(CANCEL_TIMEOUT) {
            return Ok(connection);
        }
        // No interface reset or reuse while a late completion is possible.
        // Move the reservation, duplicated fd and buffers together. Bound each
        // retry and back off on a broken driver, without blocking the caller.
        // If the OS cannot create even a cleanup thread, quarantine this
        // device until process exit instead of releasing a live transfer.
        let pending = std::mem::ManuallyDrop::new((self, connection));
        std::thread::Builder::new()
            .name("dazzit-usb-retire".into())
            .spawn(move || {
                let (mut transport, connection) = std::mem::ManuallyDrop::into_inner(pending);
                while !transport.collect(CANCEL_TIMEOUT) {
                    sleep(Duration::from_millis(500));
                    transport.cancel();
                }
                drop(transport);
                drop(connection);
            })
            .map_err(|e| io_err("start USB cleanup worker", e))?;
        Err(PlayerError::UsbHardware {
            msg: "USB transfer cancellation timed out".into(),
        })
    }
}

impl Drop for UsbFsTransport {
    fn drop(&mut self) {
        // Last resort on unwind or use outside a managed stream.
        if self.slots.iter().any(|s| s.in_flight) {
            self.cancel();
            self.collect(CANCEL_TIMEOUT);
        }
        // An outstanding URB must never point into freed memory, even after DISCARDURB.
        for slot in self.slots.drain(..).filter(|s| s.in_flight) {
            std::mem::forget(slot);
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
    let connection = StreamConnection::acquire(fd)?;
    let fd = connection.fd();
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
    let connection = transport.shutdown(connection)?;

    // 4. back to the silent (zero-bandwidth) setting, whatever happened
    let back = set_interface(connection.fd(), alt.interface_number, 0);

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
    abandoned: Arc<AtomicBool>,
}

const STOP_TIMEOUT: Duration = Duration::from_millis(200);
const DRAIN_PROGRESS_TIMEOUT: Duration = Duration::from_secs(1);

impl UsbPcmStreamHandle {
    pub fn completed_frames(&self) -> u64 {
        if self.finished() {
            0
        } else {
            self.ring.completed_frames()
        }
    }

    pub(crate) fn finished(&self) -> bool {
        self.ring.stopped() || self.worker.as_ref().is_none_or(|w| w.is_finished())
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
        let stats = self.wait_for_worker()?;
        Ok((stats, self.ring.underruns()))
    }

    fn wait_for_worker(&mut self) -> Result<StreamStats, PlayerError> {
        let Some(worker) = self.worker.take() else {
            return Ok(StreamStats::default());
        };
        // Allow long healthy drains. Once the scheduler stops, bound the
        // entire cleanup, including synchronous DISCARDURB and SETINTERFACE.
        let mut queued = self.ring.queued_frames();
        let mut deadline = Instant::now() + DRAIN_PROGRESS_TIMEOUT;
        while !worker.is_finished() {
            let now = Instant::now();
            if self.ring.stopped() {
                deadline = deadline.min(now + STOP_TIMEOUT);
            } else {
                let remaining = self.ring.queued_frames();
                if remaining < queued {
                    queued = remaining;
                    deadline = now + DRAIN_PROGRESS_TIMEOUT;
                }
            }
            if now >= deadline {
                // Detach only the worker. It owns the connection, device
                // reservation and every submitted buffer until it retires them.
                self.abandoned.store(true, Ordering::Release);
                self.stop();
                return Err(PlayerError::UsbHardware {
                    msg: "USB worker shutdown timed out".into(),
                });
            }
            sleep(Duration::from_millis(2));
        }
        worker.join().map_err(|_| PlayerError::Output {
            msg: "USB PCM stream thread panicked".into(),
        })?
    }
}

impl Drop for UsbPcmStreamHandle {
    fn drop(&mut self) {
        // A caller can release a live handle without explicitly finishing it.
        if self.worker.is_some() {
            self.stop();
            let _ = self.wait_for_worker();
        }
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
    let connection = StreamConnection::acquire(fd)?;
    let fd = connection.fd();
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
        (rate as usize / 8).max(4096)
    };
    let ring = SharedPcmRingBuffer::new(channels, rate, ring_capacity_frames);
    let ring_for_thread = Arc::clone(&ring);
    let abandoned = Arc::new(AtomicBool::new(false));
    let worker_abandoned = abandoned.clone();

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
            // Keep this open through cancellation, reaping and interface reset.
            let fd = connection.fd();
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
            let res = if consumer.cancelled() {
                Ok(StreamStats::default())
            } else {
                transport
                    .start_feedback()
                    .and_then(|_| run_stream(&mut transport, &params, &mut consumer))
            };
            // Wake producers before entering potentially blocking cleanup.
            ring_for_thread.stop();
            let connection = transport.shutdown(connection)?;
            if worker_abandoned.load(Ordering::Acquire) {
                return res;
            }
            let back = set_interface(connection.fd(), iface_num, 0);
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
        abandoned,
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
    use std::sync::mpsc;

    // A pipe reader never becomes writable. Hold a submitted transfer in
    // the real usbfs poll until stop or a simulated device hangup.
    struct HeldTransfer {
        transport: UsbFsTransport,
        waiting: Option<mpsc::Sender<()>>,
    }

    impl IsoTransport for HeldTransfer {
        fn submit(&mut self, _: usize, _: &[u32], _: &[u8]) -> Result<(), PlayerError> {
            Ok(())
        }

        fn reap(&mut self, timeout: Duration) -> Result<Option<Completion>, PlayerError> {
            if let Some(waiting) = self.waiting.take() {
                waiting.send(()).unwrap();
            }
            self.transport.reap(timeout)
        }
    }

    fn held_stream() -> (UsbPcmStreamHandle, io::PipeWriter) {
        let (reader, writer) = io::pipe().unwrap();
        let connection = duplicate_connection(reader.as_raw_fd()).unwrap();
        drop(reader);
        let (waiting, ready) = mpsc::channel();
        let ring = SharedPcmRingBuffer::new(2, 48_000, 128);
        ring.push_interleaved(&[0; 96]);
        let mut consumer = SharedPcmRingConsumer::new(ring.clone());
        let worker = std::thread::spawn(move || {
            let mut held = HeldTransfer {
                transport: UsbFsTransport::new(connection.as_raw_fd(), 7, 1, 8, 776, None),
                waiting: Some(waiting),
            };
            let params = StreamParams {
                rate: 48_000,
                channels: 2,
                slot_bytes: 2,
                slots: 1,
                packets_per_urb: 8,
                max_packet: 776,
            };
            run_stream(&mut held, &params, &mut consumer)
        });
        ready.recv_timeout(Duration::from_secs(2)).unwrap();
        (
            UsbPcmStreamHandle {
                ring,
                worker: Some(worker),
                abandoned: Arc::new(AtomicBool::new(false)),
            },
            writer,
        )
    }

    #[test]
    fn stalled_cleanup_keeps_the_duplicate_and_reservation_after_stop_returns() {
        let (reader, _writer) = io::pipe().unwrap();
        let fd = reader.as_raw_fd();
        let connection = StreamConnection::acquire(fd).unwrap();
        let (release, released) = mpsc::channel();
        let (done, finished) = mpsc::channel();
        let worker = std::thread::spawn(move || {
            released.recv().unwrap();
            assert!(connection.file.metadata().is_ok());
            drop(connection);
            done.send(()).unwrap();
            Ok(StreamStats::default())
        });
        let stream = UsbPcmStreamHandle {
            ring: SharedPcmRingBuffer::new(2, 48_000, 128),
            worker: Some(worker),
            abandoned: Arc::new(AtomicBool::new(false)),
        };
        stream.stop();
        assert!(stream.finish().is_err());
        assert!(StreamConnection::acquire(fd).is_err());
        release.send(()).unwrap();
        finished.recv_timeout(Duration::from_secs(2)).unwrap();
        assert!(StreamConnection::acquire(fd).is_ok());
    }

    #[test]
    fn stop_interrupts_a_held_transfer_without_waiting_for_data() {
        let (stream, _writer) = held_stream();
        let start = Instant::now();
        stream.stop();
        let (stats, _) = stream.finish().unwrap();
        assert!(start.elapsed() < Duration::from_millis(300));
        assert_eq!(stats.urbs_submitted, 1);
        assert_eq!(stats.urbs_completed, 0);
    }

    #[test]
    fn silent_device_cannot_hold_a_drain_open() {
        let (stream, _writer) = held_stream();
        assert!(
            matches!(stream.finish(), Err(PlayerError::UsbHardware { msg }) if msg.contains("timed out"))
        );
    }

    #[test]
    fn disconnect_during_drain_reports_hardware_error() {
        let (stream, writer) = held_stream();
        stream.mark_eof();
        drop(writer);
        assert!(
            matches!(stream.finish(), Err(PlayerError::UsbHardware { msg }) if msg.contains("poll USB transfer"))
        );
    }

    #[test]
    fn completion_only_releases_the_matching_in_flight_allocation() {
        let mut t = UsbFsTransport::new(-1, 7, 2, 8, 776, None);
        let mut stale = UsbFsTransport::new(-1, 7, 2, 8, 776, None);
        let old = UsbFsTransport::urb_ptr(&mut stale.slots[0]);
        let current = UsbFsTransport::urb_ptr(&mut t.slots[0]);
        t.slots[0].in_flight = true;
        assert!(t.retire(old).is_err());
        assert!(t.slots[0].in_flight);
        assert_eq!(t.retire(current).unwrap(), 0);
        assert!(t.retire(current).is_err());
    }

    // Known-good values from the Linux kernel / libusb for 64-bit systems.
    #[cfg(target_pointer_width = "64")]
    #[test]
    fn failed_or_short_feedback_packets_cannot_supply_stale_bytes() {
        let mut t = UsbFsTransport::new(-1, 1, 1, 8, 64, Some((0x81, 4)));
        let slot = &mut t.slots[1];
        let d = UsbFsTransport::descs(UsbFsTransport::urb_ptr(slot));
        for (i, (status, actual_length)) in [(0, 4), (1, 4), (0, 3)].into_iter().enumerate() {
            slot.data[i * 4..i * 4 + 4].copy_from_slice(&(393216 + i as u32).to_le_bytes());
            // SAFETY: the inactive mock slot owns at least FB_PACKETS descriptors.
            unsafe {
                *d.add(i) = IsoPacketDesc {
                    length: 4,
                    actual_length,
                    status,
                };
            }
        }
        assert_eq!(t.read_feedback(1), Some(393216));
    }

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
        assert_eq!(USBDEVFS_REAPURBNDELAY, 0x4008_550D);
        assert_eq!(std::mem::size_of::<UsbDevFsIoctl>(), 16);
        assert_eq!(USBDEVFS_IOCTL, 0xC010_5512);
        assert_eq!(USBDEVFS_CONNECT, 0x0000_5517);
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
        assert!(!reattach_kernel_driver(-1, 0));
        let mut t = UsbFsTransport::new(-1, 7, 2, 8, 776, Some((0x83, 4)));
        assert!(t.submit(0, &[96], &[0u8; 96]).is_err());
        assert!(t.reap(Duration::ZERO).is_err());
    }
}
