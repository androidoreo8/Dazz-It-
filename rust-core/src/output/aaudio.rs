//! Dynamic `libaaudio.so` backend for Android API 26+.
//!
//! Uses `libc::dlopen` / `libc::dlsym` so no new external crates or NDK link
//! dependencies are required. API 28+ attributes and API 36+ multi-device
//! queries are optional so Android 8.0/8.1 (API 26–27) still load cleanly.

// The single-port facts record cannot safely represent a mirrored route.
#[cfg(any(target_os = "android", test))]
fn single_device_id(result: i32, count: i32, id: i32) -> i32 {
    if result == 0 && count == 1 && id > 0 {
        id
    } else {
        -1
    }
}

#[cfg(any(target_os = "android", test))]
pub(crate) fn render_i16(ring: &super::AudioRing, out: &mut [i16]) {
    let mut scratch = [0.0f32; 512];
    for block in out.chunks_mut(scratch.len()) {
        ring.pop(&mut scratch[..block.len()]);
        for (dst, &sample) in block.iter_mut().zip(&scratch) {
            // The decoder normalizes signed PCM by 2^15. Saturating casts
            // retain -32768 while mapping positive full scale to 32767.
            *dst = (sample * 32_768.0).round() as i16;
        }
    }
}

#[cfg(target_os = "android")]
mod imp {
    use std::ffi::c_void;
    use std::ptr;
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::sync::{Arc, OnceLock};

    use libc::{c_char, RTLD_NOW};

    use crate::api::PlayerError;
    use crate::output::ring::AudioRing;
    use crate::output::{
        AudioOutputConfig, AudioOutputSink, GrantedOutputFacts, OutputBackendKind,
    };

    // Android NDK <aaudio/AAudio.h> ABI constants (API 26+ unless noted).
    const AAUDIO_OK: i32 = 0;
    const AAUDIO_ERROR_DISCONNECTED: i32 = -899;

    const AAUDIO_DIRECTION_OUTPUT: i32 = 0;

    const AAUDIO_FORMAT_PCM_I16: i32 = 1;
    const AAUDIO_FORMAT_PCM_FLOAT: i32 = 2;

    const AAUDIO_SHARING_MODE_EXCLUSIVE: i32 = 0;
    const AAUDIO_SHARING_MODE_SHARED: i32 = 1;

    const AAUDIO_PERFORMANCE_MODE_NONE: i32 = 10;
    const AAUDIO_PERFORMANCE_MODE_POWER_SAVING: i32 = 11;
    #[allow(dead_code)]
    const AAUDIO_PERFORMANCE_MODE_LOW_LATENCY: i32 = 12;

    // API 28+ audio attributes.
    const AAUDIO_USAGE_MEDIA: i32 = 1;
    const AAUDIO_CONTENT_TYPE_MUSIC: i32 = 2;

    const AAUDIO_CALLBACK_RESULT_CONTINUE: i32 = 0;
    const AAUDIO_CALLBACK_RESULT_STOP: i32 = 1;

    const AAUDIO_STREAM_STATE_PAUSING: i32 = 5;
    const AAUDIO_STREAM_STATE_FLUSHING: i32 = 7;
    const AAUDIO_STREAM_STATE_DISCONNECTED: i32 = 13;

    #[repr(C)]
    struct AAudioStreamBuilder {
        _private: [u8; 0],
    }

    #[repr(C)]
    struct AAudioStream {
        _private: [u8; 0],
    }

    type DataCallback = extern "C" fn(
        stream: *mut AAudioStream,
        user_data: *mut c_void,
        audio_data: *mut c_void,
        num_frames: i32,
    ) -> i32;

    type ErrorCallback =
        extern "C" fn(stream: *mut AAudioStream, user_data: *mut c_void, error: i32);

    type FnCreateStreamBuilder = unsafe extern "C" fn(*mut *mut AAudioStreamBuilder) -> i32;
    type FnBuilderDelete = unsafe extern "C" fn(*mut AAudioStreamBuilder) -> i32;
    type FnBuilderSetI32 = unsafe extern "C" fn(*mut AAudioStreamBuilder, i32);
    type FnBuilderSetDataCallback =
        unsafe extern "C" fn(*mut AAudioStreamBuilder, Option<DataCallback>, *mut c_void);
    type FnBuilderSetErrorCallback =
        unsafe extern "C" fn(*mut AAudioStreamBuilder, Option<ErrorCallback>, *mut c_void);
    type FnBuilderOpenStream =
        unsafe extern "C" fn(*mut AAudioStreamBuilder, *mut *mut AAudioStream) -> i32;
    type FnStreamOp = unsafe extern "C" fn(*mut AAudioStream) -> i32;
    type FnStreamGetI32 = unsafe extern "C" fn(*mut AAudioStream) -> i32;
    type FnStreamGetDeviceIds = unsafe extern "C" fn(*mut AAudioStream, *mut i32, *mut i32) -> i32;
    type FnStreamSetI32 = unsafe extern "C" fn(*mut AAudioStream, i32) -> i32;
    type FnStreamGetI64 = unsafe extern "C" fn(*mut AAudioStream) -> i64;
    type FnWaitForStateChange = unsafe extern "C" fn(*mut AAudioStream, i32, *mut i32, i64) -> i32;

    /// Resolved function table for `libaaudio.so`.
    /// The dlopen handle is intentionally kept loaded for the process lifetime so
    /// AAudio worker threads can never execute unloaded code.
    struct AaudioLib {
        create_stream_builder: FnCreateStreamBuilder,
        builder_delete: FnBuilderDelete,
        builder_set_sample_rate: FnBuilderSetI32,
        builder_set_channel_count: FnBuilderSetI32,
        builder_set_format: FnBuilderSetI32,
        builder_set_direction: FnBuilderSetI32,
        builder_set_sharing_mode: FnBuilderSetI32,
        builder_set_performance_mode: FnBuilderSetI32,
        /// API 28+ optional.
        builder_set_usage: Option<FnBuilderSetI32>,
        /// API 28+ optional.
        builder_set_content_type: Option<FnBuilderSetI32>,
        builder_set_device_id: FnBuilderSetI32,
        builder_set_buffer_capacity_in_frames: FnBuilderSetI32,
        builder_set_data_callback: FnBuilderSetDataCallback,
        builder_set_error_callback: FnBuilderSetErrorCallback,
        builder_open_stream: FnBuilderOpenStream,
        stream_request_start: FnStreamOp,
        stream_request_pause: FnStreamOp,
        stream_request_flush: FnStreamOp,
        stream_request_stop: FnStreamOp,
        stream_close: FnStreamOp,
        stream_get_sample_rate: FnStreamGetI32,
        stream_get_channel_count: FnStreamGetI32,
        stream_get_format: FnStreamGetI32,
        stream_get_sharing_mode: FnStreamGetI32,
        stream_get_device_id: FnStreamGetI32,
        stream_get_device_ids: Option<FnStreamGetDeviceIds>,
        stream_get_frames_per_burst: FnStreamGetI32,
        stream_get_buffer_size_in_frames: FnStreamGetI32,
        stream_set_buffer_size_in_frames: FnStreamSetI32,
        stream_get_xrun_count: FnStreamGetI32,
        stream_get_frames_read: FnStreamGetI64,
        stream_get_state: FnStreamGetI32,
        stream_wait_for_state_change: FnWaitForStateChange,
    }

    // All members are immutable C function pointers loaded once from libaaudio.so.
    unsafe impl Send for AaudioLib {}
    unsafe impl Sync for AaudioLib {}

    unsafe fn load_sym<T: Copy>(handle: *mut c_void, name: &[u8]) -> Option<T> {
        let ptr = libc::dlsym(handle, name.as_ptr().cast::<c_char>());
        if ptr.is_null() {
            None
        } else {
            Some(std::mem::transmute_copy::<*mut c_void, T>(&ptr))
        }
    }

    unsafe fn load_required<T: Copy>(handle: *mut c_void, name: &[u8]) -> Result<T, String> {
        load_sym::<T>(handle, name).ok_or_else(|| {
            let label = String::from_utf8_lossy(&name[..name.len().saturating_sub(1)]);
            format!("Missing required libaaudio.so symbol: {label}")
        })
    }

    fn aaudio_lib() -> Result<&'static AaudioLib, PlayerError> {
        static LIB: OnceLock<Result<AaudioLib, String>> = OnceLock::new();
        let res = LIB.get_or_init(|| unsafe {
            let handle = libc::dlopen(b"libaaudio.so\0".as_ptr().cast::<c_char>(), RTLD_NOW);
            if handle.is_null() {
                return Err("Failed to dlopen libaaudio.so".into());
            }

            Ok(AaudioLib {
                create_stream_builder: load_required(handle, b"AAudio_createStreamBuilder\0")?,
                builder_delete: load_required(handle, b"AAudioStreamBuilder_delete\0")?,
                builder_set_sample_rate: load_required(
                    handle,
                    b"AAudioStreamBuilder_setSampleRate\0",
                )?,
                builder_set_channel_count: load_required(
                    handle,
                    b"AAudioStreamBuilder_setChannelCount\0",
                )?,
                builder_set_format: load_required(handle, b"AAudioStreamBuilder_setFormat\0")?,
                builder_set_direction: load_required(
                    handle,
                    b"AAudioStreamBuilder_setDirection\0",
                )?,
                builder_set_sharing_mode: load_required(
                    handle,
                    b"AAudioStreamBuilder_setSharingMode\0",
                )?,
                builder_set_performance_mode: load_required(
                    handle,
                    b"AAudioStreamBuilder_setPerformanceMode\0",
                )?,
                // API 28+ optional symbols: must stay Option for API 26–27 compatibility.
                builder_set_usage: load_sym(handle, b"AAudioStreamBuilder_setUsage\0"),
                builder_set_content_type: load_sym(handle, b"AAudioStreamBuilder_setContentType\0"),
                builder_set_device_id: load_required(handle, b"AAudioStreamBuilder_setDeviceId\0")?,
                builder_set_buffer_capacity_in_frames: load_required(
                    handle,
                    b"AAudioStreamBuilder_setBufferCapacityInFrames\0",
                )?,
                builder_set_data_callback: load_required(
                    handle,
                    b"AAudioStreamBuilder_setDataCallback\0",
                )?,
                builder_set_error_callback: load_required(
                    handle,
                    b"AAudioStreamBuilder_setErrorCallback\0",
                )?,
                builder_open_stream: load_required(handle, b"AAudioStreamBuilder_openStream\0")?,
                stream_request_start: load_required(handle, b"AAudioStream_requestStart\0")?,
                stream_request_pause: load_required(handle, b"AAudioStream_requestPause\0")?,
                stream_request_flush: load_required(handle, b"AAudioStream_requestFlush\0")?,
                stream_request_stop: load_required(handle, b"AAudioStream_requestStop\0")?,
                stream_close: load_required(handle, b"AAudioStream_close\0")?,
                stream_get_sample_rate: load_required(handle, b"AAudioStream_getSampleRate\0")?,
                stream_get_channel_count: load_required(handle, b"AAudioStream_getChannelCount\0")?,
                stream_get_format: load_required(handle, b"AAudioStream_getFormat\0")?,
                stream_get_sharing_mode: load_required(handle, b"AAudioStream_getSharingMode\0")?,
                stream_get_device_id: load_required(handle, b"AAudioStream_getDeviceId\0")?,
                stream_get_device_ids: load_sym(handle, b"AAudioStream_getDeviceIds\0"),
                stream_get_frames_per_burst: load_required(
                    handle,
                    b"AAudioStream_getFramesPerBurst\0",
                )?,
                stream_get_buffer_size_in_frames: load_required(
                    handle,
                    b"AAudioStream_getBufferSizeInFrames\0",
                )?,
                stream_set_buffer_size_in_frames: load_required(
                    handle,
                    b"AAudioStream_setBufferSizeInFrames\0",
                )?,
                stream_get_xrun_count: load_required(handle, b"AAudioStream_getXRunCount\0")?,
                stream_get_frames_read: load_required(handle, b"AAudioStream_getFramesRead\0")?,
                stream_get_state: load_required(handle, b"AAudioStream_getState\0")?,
                stream_wait_for_state_change: load_required(
                    handle,
                    b"AAudioStream_waitForStateChange\0",
                )?,
            })
        });
        res.as_ref()
            .map_err(|msg| PlayerError::Output { msg: msg.clone() })
    }

    struct BuilderGuard {
        lib: &'static AaudioLib,
        ptr: *mut AAudioStreamBuilder,
    }

    impl Drop for BuilderGuard {
        fn drop(&mut self) {
            if !self.ptr.is_null() {
                unsafe {
                    (self.lib.builder_delete)(self.ptr);
                }
            }
        }
    }

    struct CallbackState {
        ring: Arc<AudioRing>,
        channels: usize,
        format: i32,
        stopping: AtomicBool,
        disconnected: AtomicBool,
    }

    extern "C" fn data_callback(
        stream: *mut AAudioStream,
        user_data: *mut c_void,
        audio_data: *mut c_void,
        num_frames: i32,
    ) -> i32 {
        if stream.is_null() || user_data.is_null() || audio_data.is_null() || num_frames <= 0 {
            return AAUDIO_CALLBACK_RESULT_CONTINUE;
        }
        let state = unsafe { &*user_data.cast::<CallbackState>() };
        if state.stopping.load(Ordering::Acquire) {
            return AAUDIO_CALLBACK_RESULT_STOP;
        }

        let total_samples = match (num_frames as usize).checked_mul(state.channels) {
            Some(n) if n > 0 => n,
            _ => return AAUDIO_CALLBACK_RESULT_CONTINUE,
        };

        if state.format == AAUDIO_FORMAT_PCM_I16 {
            let out =
                unsafe { std::slice::from_raw_parts_mut(audio_data.cast::<i16>(), total_samples) };
            super::render_i16(&state.ring, out);
        } else {
            let out =
                unsafe { std::slice::from_raw_parts_mut(audio_data.cast::<f32>(), total_samples) };
            state.ring.pop(out);
        }

        AAUDIO_CALLBACK_RESULT_CONTINUE
    }

    extern "C" fn error_callback(_stream: *mut AAudioStream, user_data: *mut c_void, error: i32) {
        if user_data.is_null() {
            return;
        }
        let state = unsafe { &*user_data.cast::<CallbackState>() };
        if error == AAUDIO_ERROR_DISCONNECTED {
            state.disconnected.store(true, Ordering::Release);
        }
    }

    fn output_err(op: &str, code: i32) -> PlayerError {
        PlayerError::Output {
            msg: format!("AAudio {op} failed with error {code}"),
        }
    }

    /// Active Android AAudio output stream fed by a lock-free [`AudioRing`].
    pub struct AaudioSink {
        lib: &'static AaudioLib,
        stream: *mut AAudioStream,
        callback_ctx: *mut CallbackState,
        ring: Arc<AudioRing>,
        granted: GrantedOutputFacts,
    }

    // Stream lifecycle calls are serialized through `&mut self`; cross-thread
    // reads from the callbacks use atomics only.
    unsafe impl Send for AaudioSink {}

    impl AaudioSink {
        pub(crate) fn can_enumerate_routes() -> bool {
            aaudio_lib().is_ok_and(|lib| lib.stream_get_device_ids.is_some())
        }

        /// Opens an Android AAudio output stream matching `config`.
        pub fn open(config: AudioOutputConfig) -> Result<Self, PlayerError> {
            let sample_rate = config.sample_rate.clamp(8_000, i32::MAX as u32);
            let channels = config.channels.max(1);
            let lib = aaudio_lib()?;

            let mut builder_ptr: *mut AAudioStreamBuilder = ptr::null_mut();
            let rc = unsafe { (lib.create_stream_builder)(&mut builder_ptr) };
            if rc != AAUDIO_OK || builder_ptr.is_null() {
                return Err(output_err("createStreamBuilder", rc));
            }
            let builder = BuilderGuard {
                lib,
                ptr: builder_ptr,
            };

            let target_ms = config.target_buffer_ms();
            let target_frames = ((u64::from(sample_rate) * u64::from(target_ms)) / 1_000)
                .clamp(256, i32::MAX as u64) as i32;
            let requested_capacity = target_frames.saturating_mul(2);

            let perf_mode = if config.weak_device {
                AAUDIO_PERFORMANCE_MODE_POWER_SAVING
            } else {
                AAUDIO_PERFORMANCE_MODE_NONE
            };
            let sharing_mode = if config.prefer_exclusive {
                AAUDIO_SHARING_MODE_EXCLUSIVE
            } else {
                AAUDIO_SHARING_MODE_SHARED
            };
            let requested_format = if config.prefer_pcm_i16 {
                AAUDIO_FORMAT_PCM_I16
            } else {
                AAUDIO_FORMAT_PCM_FLOAT
            };

            let ring = Arc::new(AudioRing::new(
                config.ring_capacity_frames(),
                usize::from(channels),
            ));
            // Allocated before openStream; freed strictly after AAudioStream_close.
            let callback_ctx = Box::into_raw(Box::new(CallbackState {
                ring: Arc::clone(&ring),
                channels: usize::from(channels),
                format: requested_format,
                stopping: AtomicBool::new(false),
                disconnected: AtomicBool::new(false),
            }));

            unsafe {
                (lib.builder_set_direction)(builder.ptr, AAUDIO_DIRECTION_OUTPUT);
                (lib.builder_set_sample_rate)(builder.ptr, sample_rate as i32);
                (lib.builder_set_channel_count)(builder.ptr, i32::from(channels));
                (lib.builder_set_format)(builder.ptr, requested_format);
                (lib.builder_set_sharing_mode)(builder.ptr, sharing_mode);
                (lib.builder_set_performance_mode)(builder.ptr, perf_mode);
                if let Some(set_usage) = lib.builder_set_usage {
                    set_usage(builder.ptr, AAUDIO_USAGE_MEDIA);
                }
                if let Some(set_content_type) = lib.builder_set_content_type {
                    set_content_type(builder.ptr, AAUDIO_CONTENT_TYPE_MUSIC);
                }
                if let Some(dev_id) = config.device_id.filter(|&id| id > 0) {
                    (lib.builder_set_device_id)(builder.ptr, dev_id);
                }
                (lib.builder_set_buffer_capacity_in_frames)(builder.ptr, requested_capacity);
                (lib.builder_set_data_callback)(
                    builder.ptr,
                    Some(data_callback),
                    callback_ctx.cast::<c_void>(),
                );
                (lib.builder_set_error_callback)(
                    builder.ptr,
                    Some(error_callback),
                    callback_ctx.cast::<c_void>(),
                );
            }

            let mut stream: *mut AAudioStream = ptr::null_mut();
            let open_rc = unsafe { (lib.builder_open_stream)(builder.ptr, &mut stream) };
            if open_rc != AAUDIO_OK || stream.is_null() {
                if !stream.is_null() {
                    unsafe {
                        (lib.stream_close)(stream);
                    }
                }
                unsafe {
                    drop(Box::from_raw(callback_ctx));
                }
                return Err(output_err("openStream", open_rc));
            }

            let actual_rate = unsafe { (lib.stream_get_sample_rate)(stream) }.max(0) as u32;
            let actual_channels = unsafe { (lib.stream_get_channel_count)(stream) }.max(1) as u8;
            let actual_format = unsafe { (lib.stream_get_format)(stream) };
            let actual_sharing = unsafe { (lib.stream_get_sharing_mode)(stream) };
            let burst = unsafe { (lib.stream_get_frames_per_burst)(stream) }.max(1);

            // Reject incompatible format mismatch cleanly rather than writing garbage.
            if actual_format != AAUDIO_FORMAT_PCM_FLOAT && actual_format != AAUDIO_FORMAT_PCM_I16 {
                unsafe {
                    (lib.stream_close)(stream);
                    drop(Box::from_raw(callback_ctx));
                }
                return Err(PlayerError::Output {
                    msg: format!("AAudio returned unsupported sample format {actual_format}"),
                });
            }

            // Update callback state with the actually granted format & channel count
            // BEFORE the stream is started.
            unsafe {
                (*callback_ctx).format = actual_format;
                (*callback_ctx).channels = usize::from(actual_channels);
            }

            // Rebuild the ring if Android granted a different channel count.
            let ring = if usize::from(actual_channels) != usize::from(channels) {
                let rebuilt = Arc::new(AudioRing::new(
                    config.ring_capacity_frames(),
                    usize::from(actual_channels),
                ));
                unsafe {
                    let old_ctx = &mut *callback_ctx;
                    old_ctx.ring = Arc::clone(&rebuilt);
                }
                rebuilt
            } else {
                ring
            };

            // Size the stream buffer to multiples of frames_per_burst around target_ms.
            let burst_u32 = burst as u32;
            let desired_bursts = (target_frames as u32).div_ceil(burst_u32).max(2);
            let desired_frames = desired_bursts
                .saturating_mul(burst_u32)
                .min(i32::MAX as u32) as i32;
            let _ = unsafe { (lib.stream_set_buffer_size_in_frames)(stream, desired_frames) };
            let actual_buffer =
                unsafe { (lib.stream_get_buffer_size_in_frames)(stream) }.max(0) as u32;

            let (bit_depth, is_float) = match actual_format {
                AAUDIO_FORMAT_PCM_FLOAT => (32, true),
                AAUDIO_FORMAT_PCM_I16 => (16, false),
                _ => (0, false),
            };

            let granted = GrantedOutputFacts {
                sample_rate: actual_rate,
                channels: actual_channels,
                bit_depth,
                is_float,
                is_exclusive: actual_sharing == AAUDIO_SHARING_MODE_EXCLUSIVE,
                sharing_mode: actual_sharing,
                device_id: -1, // Queried live in granted_facts.
                frames_per_burst: burst as u32,
                buffer_size_frames: actual_buffer,
                backend: OutputBackendKind::Aaudio,
            };

            Ok(Self {
                lib,
                stream,
                callback_ctx,
                ring,
                granted,
            })
        }

        fn callback_state(&self) -> &CallbackState {
            unsafe { &*self.callback_ctx }
        }

        fn wait_while(&self, state: i32) -> Result<(), PlayerError> {
            let mut next = state;
            let rc = unsafe {
                (self.lib.stream_wait_for_state_change)(self.stream, state, &mut next, 250_000_000)
            };
            if rc != AAUDIO_OK {
                return Err(output_err("waitForStateChange", rc));
            }
            Ok(())
        }

        // Called on the owning thread, never from the real-time callback.
        fn live_device_id(&self) -> i32 {
            if self.is_disconnected() {
                return -1;
            }
            if let Some(get_ids) = self.lib.stream_get_device_ids {
                // API 36+ returns OUT_OF_RANGE and the actual count if more
                // than one port is active. Never fall back to the first port.
                let mut id = -1;
                let mut count = 1;
                let result = unsafe { get_ids(self.stream, &mut id, &mut count) };
                super::single_device_id(result, count, id)
            } else {
                let id = unsafe { (self.lib.stream_get_device_id)(self.stream) };
                super::single_device_id(AAUDIO_OK, 1, id)
            }
        }
    }

    impl AudioOutputSink for AaudioSink {
        fn start(&mut self) -> Result<(), PlayerError> {
            self.ring.set_paused(false);
            self.callback_state()
                .stopping
                .store(false, Ordering::Release);
            let rc = unsafe { (self.lib.stream_request_start)(self.stream) };
            if rc != AAUDIO_OK {
                Err(output_err("requestStart", rc))
            } else {
                Ok(())
            }
        }

        fn pause(&mut self) -> Result<(), PlayerError> {
            self.ring.set_paused(true);
            let rc = unsafe { (self.lib.stream_request_pause)(self.stream) };
            if rc != AAUDIO_OK {
                Err(output_err("requestPause", rc))
            } else {
                Ok(())
            }
        }

        fn resume(&mut self) -> Result<(), PlayerError> {
            self.ring.set_paused(false);
            let rc = unsafe { (self.lib.stream_request_start)(self.stream) };
            if rc != AAUDIO_OK {
                Err(output_err("requestStart (resume)", rc))
            } else {
                Ok(())
            }
        }

        fn flush(&mut self) -> Result<(), PlayerError> {
            self.ring.clear();
            // AAudio rejects flush while still pausing. A paused seek must
            // also finish flushing before requestStart can resume it.
            let paused = self.ring.is_paused();
            if paused {
                self.wait_while(AAUDIO_STREAM_STATE_PAUSING)?;
            }
            let rc = unsafe { (self.lib.stream_request_flush)(self.stream) };
            if rc != AAUDIO_OK {
                Err(output_err("requestFlush", rc))
            } else if paused {
                self.wait_while(AAUDIO_STREAM_STATE_FLUSHING)
            } else {
                Ok(())
            }
        }

        fn stop(&mut self) -> Result<(), PlayerError> {
            self.ring.set_paused(true);
            self.callback_state()
                .stopping
                .store(true, Ordering::Release);
            let rc = unsafe { (self.lib.stream_request_stop)(self.stream) };
            if rc != AAUDIO_OK {
                Err(output_err("requestStop", rc))
            } else {
                Ok(())
            }
        }

        fn ring(&self) -> Arc<AudioRing> {
            Arc::clone(&self.ring)
        }

        fn granted_facts(&self) -> GrantedOutputFacts {
            GrantedOutputFacts {
                device_id: self.live_device_id(),
                ..self.granted
            }
        }

        fn underrun_count(&self) -> u32 {
            let xruns = unsafe { (self.lib.stream_get_xrun_count)(self.stream) }.max(0) as u64;
            let ring_runs = self.ring.underruns();
            xruns.saturating_add(ring_runs).min(u32::MAX as u64) as u32
        }

        fn frames_played(&self) -> u64 {
            unsafe { (self.lib.stream_get_frames_read)(self.stream) }.max(0) as u64
        }

        fn is_disconnected(&self) -> bool {
            if self.callback_state().disconnected.load(Ordering::Acquire) {
                return true;
            }
            unsafe { (self.lib.stream_get_state)(self.stream) == AAUDIO_STREAM_STATE_DISCONNECTED }
        }
    }

    impl Drop for AaudioSink {
        fn drop(&mut self) {
            if !self.callback_ctx.is_null() {
                unsafe {
                    (*self.callback_ctx).stopping.store(true, Ordering::Release);
                }
            }
            self.ring.set_paused(true);
            if !self.stream.is_null() {
                unsafe {
                    let _ = (self.lib.stream_request_stop)(self.stream);
                    let _ = (self.lib.stream_close)(self.stream);
                }
                self.stream = ptr::null_mut();
            }
            // Free callback user-data strictly after AAudioStream_close returns.
            if !self.callback_ctx.is_null() {
                unsafe {
                    drop(Box::from_raw(self.callback_ctx));
                }
                self.callback_ctx = ptr::null_mut();
            }
        }
    }
}

#[cfg(not(target_os = "android"))]
mod imp {
    use std::sync::Arc;

    use crate::api::PlayerError;
    use crate::output::ring::AudioRing;
    use crate::output::{AudioOutputConfig, AudioOutputSink, GrantedOutputFacts};

    enum Never {}

    /// Host stub for non-Android builds. Always returns an error from [`open`].
    pub struct AaudioSink {
        never: Never,
    }

    impl AaudioSink {
        pub(crate) fn can_enumerate_routes() -> bool {
            false
        }

        pub fn open(_config: AudioOutputConfig) -> Result<Self, PlayerError> {
            Err(PlayerError::Output {
                msg: "AAudio is only available on Android".into(),
            })
        }
    }

    impl AudioOutputSink for AaudioSink {
        fn start(&mut self) -> Result<(), PlayerError> {
            match self.never {}
        }
        fn pause(&mut self) -> Result<(), PlayerError> {
            match self.never {}
        }
        fn resume(&mut self) -> Result<(), PlayerError> {
            match self.never {}
        }
        fn flush(&mut self) -> Result<(), PlayerError> {
            match self.never {}
        }
        fn stop(&mut self) -> Result<(), PlayerError> {
            match self.never {}
        }
        fn ring(&self) -> Arc<AudioRing> {
            match self.never {}
        }
        fn granted_facts(&self) -> GrantedOutputFacts {
            match self.never {}
        }
        fn underrun_count(&self) -> u32 {
            match self.never {}
        }
        fn frames_played(&self) -> u64 {
            match self.never {}
        }
        fn is_disconnected(&self) -> bool {
            match self.never {}
        }
    }
}

pub use imp::AaudioSink;

#[cfg(test)]
mod tests {
    use super::single_device_id;

    #[test]
    fn integer_callback_round_trips_every_word_and_saturates_overloads() {
        let ring = crate::output::AudioRing::new(512, 2);
        let samples: Vec<_> = (i16::MIN..=i16::MAX).collect();
        for block in samples.chunks(1024) {
            let pcm: Vec<_> = block.iter().map(|&v| f32::from(v) / 32768.0).collect();
            assert_eq!(ring.push(&pcm), pcm.len());
            let mut out = [0; 1024];
            super::render_i16(&ring, &mut out);
            assert_eq!(out, block);
        }
        assert_eq!(ring.push(&[-1.25, 1.25, -1.0, 1.0]), 4);
        let mut out = [1; 6];
        super::render_i16(&ring, &mut out);
        assert_eq!(out, [i16::MIN, i16::MAX, i16::MIN, i16::MAX, 0, 0]);
    }

    #[test]
    fn only_one_confirmed_live_port_is_reportable() {
        assert_eq!(single_device_id(0, 1, 42), 42);
        for (result, count, id) in [
            (0, 0, 42),
            (0, 2, 42),
            (-1, 2, 42),
            (-1, 1, 42),
            (0, 1, 0),
            (0, 1, -3),
        ] {
            assert_eq!(single_device_id(result, count, id), -1);
        }
    }
}
