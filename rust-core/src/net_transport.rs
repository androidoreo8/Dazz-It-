//! Pure-Rust LAN, UPnP SSDP, HTTP/1.1 Range Relay, and Local HTTP Client helpers.
//!
//! Clean-room implementation using only `std` (zero external crates) so Android, iOS,
//! and desktop targets share identical SSDP discovery, token-guarded HTTP byte-range
//! audio relaying, and local-network HTTP/1.1 transport logic.

use std::collections::HashSet;
use std::io::{self, BufRead, BufReader, Read, Seek, SeekFrom, Write};
use std::net::{
    IpAddr, Ipv4Addr, SocketAddr, SocketAddrV4, TcpListener, TcpStream, ToSocketAddrs, UdpSocket,
};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

// ============================================================================
// Constants
// ============================================================================

pub const UPNP_SSDP_ADDRESS: &str = "239.255.255.250";
pub const UPNP_SSDP_PORT: u16 = 1900;
pub const UPNP_RENDERER_DEVICE: &str = "urn:schemas-upnp-org:device:MediaRenderer:1";
pub const UPNP_AV_TRANSPORT_SERVICE: &str = "urn:schemas-upnp-org:service:AVTransport:1";
pub const DLNA_ORG_FEATURES: &str =
    "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000";

pub const MAX_RESPONSE_BYTES: usize = 512 * 1024;
const MAX_HEADER_LINE_BYTES: usize = 8 * 1024;
const MAX_HEADERS: usize = 100;
const MAX_SSDP_DEVICES: usize = 48;
const MAX_RELAY_CONNECTIONS: usize = 8;
const STREAM_CHUNK_BYTES: usize = 64 * 1024;
const MIN_SSDP_TIMEOUT_MS: u64 = 200;
const MAX_SSDP_TIMEOUT_MS: u64 = 5_000;

static TOKEN_COUNTER: AtomicU64 = AtomicU64::new(1);

// ============================================================================
// Local / Private Network Guards
// ============================================================================

/// Returns `true` only for loopback, RFC 1918 private, link-local, or IPv6 ULA addresses.
/// Rejects public internet, multicast, unspecified, and broadcast addresses.
pub fn is_local_ip(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => is_local_ipv4(v4),
        IpAddr::V6(v6) => {
            if let Some(mapped) = v6.to_ipv4_mapped() {
                return is_local_ipv4(mapped);
            }
            if v6.is_loopback() {
                return true;
            }
            let first = v6.segments()[0];
            // Unique local (fc00::/7) or link-local unicast (fe80::/10)
            (first & 0xfe00) == 0xfc00 || (first & 0xffc0) == 0xfe80
        }
    }
}

fn is_local_ipv4(v4: Ipv4Addr) -> bool {
    v4.is_loopback() || v4.is_private() || v4.is_link_local()
}

/// Generates a 128-bit opaque hex token using OS time, stack address entropy,
/// and a process-wide monotonic counter (pure `std`, zero external crates).
fn generate_opaque_token() -> String {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_nanos();
    let seq = TOKEN_COUNTER.fetch_add(1, Ordering::Relaxed);
    let local_marker = &seq as *const u64 as usize as u64;
    let hi = (nanos as u64)
        .rotate_left(17)
        .wrapping_mul(0x9E37_79B9_7F4A_7C15)
        ^ local_marker;
    let lo = ((nanos >> 64) as u64)
        .wrapping_add(seq.wrapping_mul(0xBF58_476D_1CE4_E5B9))
        .rotate_left(31)
        ^ hi.wrapping_mul(0x94D0_49BB_1331_11EB);
    format!("{hi:016x}{lo:016x}")
}

// ============================================================================
// 1. Pure-Rust UPnP SSDP UDP Multicast Discovery
// ============================================================================

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DiscoveredSsdpDevice {
    pub location: String,
    pub usn: Option<String>,
    pub st: Option<String>,
    pub server: Option<String>,
    pub remote_ip: String,
}

/// Builds an SSDP `M-SEARCH` UDP request payload for the given search target.
pub fn build_ssdp_msearch(target: &str) -> Vec<u8> {
    let req = format!(
        "M-SEARCH * HTTP/1.1\r\nHOST: {UPNP_SSDP_ADDRESS}:{UPNP_SSDP_PORT}\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: {target}\r\n\r\n"
    );
    req.into_bytes()
}

/// Parses an SSDP `HTTP/1.x 200` discovery reply into a structured device record.
pub fn parse_ssdp_reply(raw: &str, remote_ip: IpAddr) -> Option<DiscoveredSsdpDevice> {
    let mut lines = raw.lines().map(str::trim);
    let status = lines.next()?;
    if !status.starts_with("HTTP/1.") || !status.contains(" 200") {
        return None;
    }

    let mut location: Option<String> = None;
    let mut usn: Option<String> = None;
    let mut st: Option<String> = None;
    let mut server: Option<String> = None;

    for line in lines {
        if line.is_empty() {
            break;
        }
        if let Some((key, val)) = line.split_once(':') {
            let val = val.trim();
            if val.is_empty() {
                continue;
            }
            if key.eq_ignore_ascii_case("location") {
                if val
                    .get(..7)
                    .map(|p| p.eq_ignore_ascii_case("http://"))
                    .unwrap_or(false)
                {
                    location = Some(val.to_string());
                }
            } else if key.eq_ignore_ascii_case("usn") {
                usn = Some(val.to_string());
            } else if key.eq_ignore_ascii_case("st") {
                st = Some(val.to_string());
            } else if key.eq_ignore_ascii_case("server") {
                server = Some(val.to_string());
            }
        }
    }

    Some(DiscoveredSsdpDevice {
        location: location?,
        usn,
        st,
        server,
        remote_ip: remote_ip.to_string(),
    })
}

/// Sends SSDP `M-SEARCH` queries to `239.255.255.250:1900` and collects deduplicated
/// replies within `timeout_ms` (clamped to `200..=5000` ms).
pub fn discover_upnp_ssdp(
    bind_ip: Option<Ipv4Addr>,
    search_targets: &[&str],
    timeout_ms: u64,
) -> io::Result<Vec<DiscoveredSsdpDevice>> {
    let clamped_ms = timeout_ms.clamp(MIN_SSDP_TIMEOUT_MS, MAX_SSDP_TIMEOUT_MS);
    let default_targets = [UPNP_RENDERER_DEVICE, UPNP_AV_TRANSPORT_SERVICE];
    let targets = if search_targets.is_empty() {
        &default_targets[..]
    } else {
        search_targets
    };

    let local = bind_ip.unwrap_or(Ipv4Addr::UNSPECIFIED);
    let socket = UdpSocket::bind(SocketAddrV4::new(local, 0))?;
    let _ = socket.set_multicast_ttl_v4(2);
    let read_slice = Duration::from_millis(250.min(clamped_ms));
    socket.set_read_timeout(Some(read_slice))?;

    let group_addr = SocketAddrV4::new(
        UPNP_SSDP_ADDRESS
            .parse::<Ipv4Addr>()
            .expect("valid SSDP multicast address"),
        UPNP_SSDP_PORT,
    );

    // Send twice for UDP reliability.
    for _ in 0..2 {
        for target in targets {
            let payload = build_ssdp_msearch(target);
            let _ = socket.send_to(&payload, group_addr);
        }
    }

    let deadline = Instant::now() + Duration::from_millis(clamped_ms);
    let mut buf = [0u8; 4096];
    let mut seen_locations = HashSet::new();
    let mut devices = Vec::new();

    while Instant::now() < deadline && devices.len() < MAX_SSDP_DEVICES {
        let (len, src) = match socket.recv_from(&mut buf) {
            Ok(pair) => pair,
            Err(e)
                if matches!(
                    e.kind(),
                    io::ErrorKind::WouldBlock | io::ErrorKind::TimedOut
                ) =>
            {
                continue;
            }
            Err(e) => return Err(e),
        };

        if !is_local_ip(src.ip()) {
            continue;
        }
        let Ok(text) = std::str::from_utf8(&buf[..len]) else {
            continue;
        };
        let Some(device) = parse_ssdp_reply(text, src.ip()) else {
            continue;
        };
        // Only accept locations hosted by the device that answered when host is an IP literal.
        if let Ok(parsed) = parse_http_url(&device.location) {
            let clean_host = parsed.host.trim_start_matches('[').trim_end_matches(']');
            if let Ok(loc_ip) = clean_host.parse::<IpAddr>() {
                if loc_ip != src.ip() {
                    continue;
                }
            }
        }
        if seen_locations.insert(device.location.clone()) {
            devices.push(device);
        }
    }

    Ok(devices)
}

// ============================================================================
// 2. Pure-Rust HTTP/1.1 Range-Request Parser & Response Builder
// ============================================================================

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ByteRange {
    /// No usable `Range` header: serve the complete resource (`200 OK`).
    Whole,
    /// Single satisfiable byte range (`206 Partial Content`, inclusive `start..=end`).
    Part { start: u64, end: u64 },
    /// Range cannot be satisfied for the resource length (`416 Range Not Satisfiable`).
    Unsatisfiable,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpRangeRequest {
    pub method: String,
    pub path: String,
    pub range_header: Option<String>,
}

/// Parses an HTTP/1.x request head into method, request target path, and optional `Range` header.
pub fn parse_http_request_head(head: &str) -> Option<HttpRangeRequest> {
    let mut lines = head.lines();
    let request_line = lines.next()?.trim_end_matches('\r');
    let mut parts = request_line.split_whitespace();
    let method = parts.next()?;
    let path = parts.next()?;
    let version = parts.next()?;
    if !version.starts_with("HTTP/1.") {
        return None;
    }
    if method.is_empty() || path.is_empty() {
        return None;
    }
    if method.bytes().any(|b| !(0x21..=0x7e).contains(&b)) {
        return None;
    }
    if path.bytes().any(|b| b < 0x21 || b == 0x7f) {
        return None;
    }

    let mut range_header = None;
    for (idx, raw_line) in lines.enumerate() {
        if idx >= MAX_HEADERS {
            break;
        }
        let line = raw_line.trim_end_matches('\r');
        if line.is_empty() {
            break;
        }
        if let Some((name, value)) = line.split_once(':') {
            if name.trim().eq_ignore_ascii_case("range") {
                range_header = Some(value.trim().to_string());
            }
        }
    }

    Some(HttpRangeRequest {
        method: method.to_ascii_uppercase(),
        path: path.to_string(),
        range_header,
    })
}

/// Parses a single RFC 7233 byte range header (`bytes=start-end`, `bytes=start-`, `bytes=-suffix`).
/// Malformed or multi-range headers are ignored and return `ByteRange::Whole`.
pub fn parse_byte_range(header: Option<&str>, total_length: u64) -> ByteRange {
    let Some(raw) = header else {
        return ByteRange::Whole;
    };
    let trimmed = raw.trim();
    let Some(prefix) = trimmed.get(..5) else {
        return ByteRange::Whole;
    };
    if !prefix.eq_ignore_ascii_case("bytes") {
        return ByteRange::Whole;
    }
    let after_bytes = trimmed[5..].trim_start();
    let Some(spec) = after_bytes.strip_prefix('=') else {
        return ByteRange::Whole;
    };
    let spec = spec.trim();
    // Single range only: reject comma-separated multi-ranges.
    if spec.contains(',') {
        return ByteRange::Whole;
    }
    let Some((first_raw, last_raw)) = spec.split_once('-') else {
        return ByteRange::Whole;
    };
    let first = first_raw.trim();
    let last = last_raw.trim();

    if first.is_empty() && last.is_empty() {
        return ByteRange::Whole;
    }
    if first.is_empty() {
        // Suffix range: bytes=-N
        if !last.bytes().all(|b| b.is_ascii_digit()) {
            return ByteRange::Whole;
        }
        let Ok(suffix) = last.parse::<u64>() else {
            return ByteRange::Whole;
        };
        if suffix == 0 || total_length == 0 {
            return ByteRange::Unsatisfiable;
        }
        return ByteRange::Part {
            start: total_length.saturating_sub(suffix),
            end: total_length - 1,
        };
    }

    if !first.bytes().all(|b| b.is_ascii_digit()) {
        return ByteRange::Whole;
    }
    let Ok(start) = first.parse::<u64>() else {
        return ByteRange::Whole;
    };

    let end_opt = if last.is_empty() {
        None
    } else {
        if !last.bytes().all(|b| b.is_ascii_digit()) {
            return ByteRange::Whole;
        }
        let Ok(end) = last.parse::<u64>() else {
            return ByteRange::Whole;
        };
        Some(end)
    };

    if let Some(end) = end_opt {
        if end < start {
            return ByteRange::Whole;
        }
    }
    if start >= total_length {
        return ByteRange::Unsatisfiable;
    }
    let end = end_opt.unwrap_or(total_length - 1).min(total_length - 1);
    ByteRange::Part { start, end }
}

/// Maps common audio file extensions to MIME content types.
pub fn audio_content_type_for_extension(ext: &str) -> &'static str {
    match ext.trim_start_matches('.').to_ascii_lowercase().as_str() {
        "flac" => "audio/flac",
        "wav" | "wave" => "audio/wav",
        "mp3" | "mpeg" => "audio/mpeg",
        "m4a" | "mp4" | "aac" | "alac" => "audio/mp4",
        "ogg" | "oga" => "audio/ogg",
        "opus" => "audio/opus",
        "aif" | "aiff" => "audio/aiff",
        "dsf" => "audio/dsf",
        "dff" => "audio/dff",
        "wv" => "audio/x-wavpack",
        _ => "application/octet-stream",
    }
}

/// Builds complete HTTP/1.1 response status line and headers (ending with `\r\n\r\n`)
/// for byte-range audio serving and standard error statuses.
pub fn build_http_range_response_headers(
    status_code: u16,
    content_type: &str,
    total_length: u64,
    range: &ByteRange,
) -> String {
    let reason = match status_code {
        200 => "OK",
        204 => "No Content",
        206 => "Partial Content",
        404 => "Not Found",
        405 => "Method Not Allowed",
        416 => "Range Not Satisfiable",
        _ => "Internal Server Error",
    };

    let mut out = String::with_capacity(256);
    out.push_str(&format!("HTTP/1.1 {status_code} {reason}\r\n"));

    match status_code {
        200 | 206 => {
            let (content_len, content_range) = match (status_code, range) {
                (206, ByteRange::Part { start, end }) => (
                    end.saturating_sub(*start).saturating_add(1),
                    Some(format!("bytes {start}-{end}/{total_length}")),
                ),
                _ => (total_length, None),
            };
            let safe_type = sanitize_header_value(content_type);
            out.push_str(&format!("Content-Type: {safe_type}\r\n"));
            out.push_str(&format!("Content-Length: {content_len}\r\n"));
            out.push_str("Accept-Ranges: bytes\r\n");
            if let Some(cr) = content_range {
                out.push_str(&format!("Content-Range: {cr}\r\n"));
            }
            out.push_str("Access-Control-Allow-Origin: *\r\n");
            out.push_str(
                "Access-Control-Expose-Headers: Accept-Ranges, Content-Length, Content-Range\r\n",
            );
            out.push_str("transferMode.dlna.org: Streaming\r\n");
            out.push_str(&format!(
                "contentFeatures.dlna.org: {DLNA_ORG_FEATURES}\r\n"
            ));
        }
        204 => {
            out.push_str("Access-Control-Allow-Origin: *\r\n");
            out.push_str("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n");
            out.push_str("Access-Control-Allow-Headers: Range\r\n");
        }
        405 => {
            out.push_str("Allow: GET, HEAD, OPTIONS\r\n");
            out.push_str("Content-Length: 0\r\n");
        }
        416 => {
            out.push_str(&format!("Content-Range: bytes */{total_length}\r\n"));
            out.push_str("Content-Length: 0\r\n");
        }
        _ => {
            out.push_str("Content-Length: 0\r\n");
        }
    }

    out.push_str("Connection: close\r\n\r\n");
    out
}

fn sanitize_header_value(value: &str) -> String {
    value
        .chars()
        .filter(|c| !matches!(c, '\r' | '\n' | '\0'))
        .collect()
}

// ============================================================================
// 3. Token-Guarded Local Loopback/LAN Audio Relay Server
// ============================================================================

#[derive(Clone)]
enum RelaySource {
    Bytes {
        data: Arc<[u8]>,
        content_type: String,
    },
    File {
        path: PathBuf,
        total_length: u64,
        content_type: String,
    },
}

impl RelaySource {
    fn total_length(&self) -> u64 {
        match self {
            RelaySource::Bytes { data, .. } => data.len() as u64,
            RelaySource::File { total_length, .. } => *total_length,
        }
    }

    fn content_type(&self) -> &str {
        match self {
            RelaySource::Bytes { content_type, .. } => content_type,
            RelaySource::File { content_type, .. } => content_type,
        }
    }
}

struct PublishedItem {
    path: String,
    source: RelaySource,
}

struct RelayState {
    published: Mutex<Option<PublishedItem>>,
    shutdown: AtomicBool,
    active_connections: AtomicUsize,
}

/// Single-bind local HTTP/1.1 byte-range relay server.
///
/// Serves only the currently registered opaque-token URL path (read-only),
/// blocking path traversal, unauthenticated access, and non-LAN peers.
pub struct LocalRelayServer {
    bind_ip: IpAddr,
    port: u16,
    state: Arc<RelayState>,
    accept_thread: Mutex<Option<JoinHandle<()>>>,
}

impl LocalRelayServer {
    /// Starts a relay server bound to `bind_ip:0`. Rejects non-local/public bind addresses.
    pub fn start(bind_ip: IpAddr) -> io::Result<Self> {
        if !is_local_ip(bind_ip) {
            return Err(io::Error::new(
                io::ErrorKind::PermissionDenied,
                "Relay server may only bind to a local or private address",
            ));
        }
        let listener = TcpListener::bind(SocketAddr::new(bind_ip, 0))?;
        let port = listener.local_addr()?.port();
        let state = Arc::new(RelayState {
            published: Mutex::new(None),
            shutdown: AtomicBool::new(false),
            active_connections: AtomicUsize::new(0),
        });
        let accept_state = Arc::clone(&state);
        let handle = thread::Builder::new()
            .name("dazzit-relay-accept".to_string())
            .spawn(move || accept_loop(listener, accept_state))?;

        Ok(Self {
            bind_ip,
            port,
            state,
            accept_thread: Mutex::new(Some(handle)),
        })
    }

    pub fn bind_ip(&self) -> IpAddr {
        self.bind_ip
    }

    pub fn port(&self) -> u16 {
        self.port
    }

    /// Registers an in-memory byte buffer under a new opaque token URL.
    pub fn publish_bytes(&self, data: Vec<u8>, content_type: &str, extension: &str) -> String {
        let path = build_token_path(extension);
        let url = self.format_url(&path);
        let source = RelaySource::Bytes {
            data: Arc::from(data),
            content_type: sanitize_header_value(content_type),
        };
        if let Ok(mut guard) = self.state.published.lock() {
            *guard = Some(PublishedItem { path, source });
        }
        url
    }

    /// Registers a regular local file under a new opaque token URL.
    pub fn publish_file(
        &self,
        path: &Path,
        content_type: &str,
        extension: &str,
    ) -> io::Result<String> {
        let meta = std::fs::metadata(path)?;
        if !meta.is_file() {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "Relay source must be a regular file",
            ));
        }
        let canonical = std::fs::canonicalize(path)?;
        let token_path = build_token_path(extension);
        let url = self.format_url(&token_path);
        let source = RelaySource::File {
            path: canonical,
            total_length: meta.len(),
            content_type: sanitize_header_value(content_type),
        };
        if let Ok(mut guard) = self.state.published.lock() {
            *guard = Some(PublishedItem {
                path: token_path,
                source,
            });
        }
        Ok(url)
    }

    /// Revokes the currently published token so subsequent requests return `404 Not Found`.
    pub fn revoke(&self) {
        if let Ok(mut guard) = self.state.published.lock() {
            *guard = None;
        }
    }

    /// Stops accepting new connections and joins the accept thread.
    pub fn close(&self) {
        self.state.shutdown.store(true, Ordering::SeqCst);
        self.revoke();
        // Wake the blocking `accept()` call with a short loopback connect.
        let wake_addr = SocketAddr::new(self.bind_ip, self.port);
        let _ = TcpStream::connect_timeout(&wake_addr, Duration::from_millis(100));
        if let Ok(mut guard) = self.accept_thread.lock() {
            if let Some(handle) = guard.take() {
                let _ = handle.join();
            }
        }
    }

    fn format_url(&self, path: &str) -> String {
        match self.bind_ip {
            IpAddr::V4(v4) => format!("http://{v4}:{}{path}", self.port),
            IpAddr::V6(v6) => format!("http://[{v6}]:{}{path}", self.port),
        }
    }
}

impl Drop for LocalRelayServer {
    fn drop(&mut self) {
        self.close();
    }
}

fn build_token_path(extension: &str) -> String {
    let token = generate_opaque_token();
    let clean_ext: String = extension
        .trim_start_matches('.')
        .chars()
        .filter(|c| c.is_ascii_alphanumeric())
        .take(6)
        .collect::<String>()
        .to_ascii_lowercase();
    if clean_ext.is_empty() {
        format!("/{token}/track")
    } else {
        format!("/{token}/track.{clean_ext}")
    }
}

fn accept_loop(listener: TcpListener, state: Arc<RelayState>) {
    while !state.shutdown.load(Ordering::SeqCst) {
        let Ok((stream, peer)) = listener.accept() else {
            continue;
        };
        if state.shutdown.load(Ordering::SeqCst) {
            break;
        }
        if !is_local_ip(peer.ip()) {
            continue;
        }
        let current = state.active_connections.fetch_add(1, Ordering::AcqRel);
        if current >= MAX_RELAY_CONNECTIONS {
            state.active_connections.fetch_sub(1, Ordering::AcqRel);
            continue;
        }
        let worker_state = Arc::clone(&state);
        let spawn_res = thread::Builder::new()
            .name("dazzit-relay-worker".to_string())
            .spawn(move || {
                let _ = serve_relay_connection(stream, &worker_state);
                worker_state
                    .active_connections
                    .fetch_sub(1, Ordering::AcqRel);
            });
        if spawn_res.is_err() {
            state.active_connections.fetch_sub(1, Ordering::AcqRel);
        }
    }
}

fn serve_relay_connection(mut stream: TcpStream, state: &RelayState) -> io::Result<()> {
    stream.set_read_timeout(Some(Duration::from_secs(15)))?;
    stream.set_write_timeout(Some(Duration::from_secs(15)))?;

    let mut reader = BufReader::new(stream.try_clone()?);
    let mut head = String::new();
    for idx in 0..=MAX_HEADERS {
        let line = read_bounded_line(&mut reader, MAX_HEADER_LINE_BYTES)?;
        if line.is_empty() {
            break;
        }
        head.push_str(&line);
        head.push('\n');
        if idx == MAX_HEADERS {
            return Ok(());
        }
    }

    let Some(req) = parse_http_request_head(&head) else {
        let headers = build_http_range_response_headers(404, "", 0, &ByteRange::Whole);
        stream.write_all(headers.as_bytes())?;
        return stream.flush();
    };

    // Strip query string if any; require exact opaque-token path match.
    let req_path = req.path.split('?').next().unwrap_or(&req.path);
    if req_path.contains("..") || req_path.contains('\\') {
        let headers = build_http_range_response_headers(404, "", 0, &ByteRange::Whole);
        stream.write_all(headers.as_bytes())?;
        return stream.flush();
    }

    let source = {
        let guard = state
            .published
            .lock()
            .map_err(|_| io::Error::other("relay lock poisoned"))?;
        match guard.as_ref() {
            Some(item) if item.path == req_path => item.source.clone(),
            _ => {
                drop(guard);
                let headers = build_http_range_response_headers(404, "", 0, &ByteRange::Whole);
                stream.write_all(headers.as_bytes())?;
                return stream.flush();
            }
        }
    };

    if req.method == "OPTIONS" {
        let headers = build_http_range_response_headers(204, "", 0, &ByteRange::Whole);
        stream.write_all(headers.as_bytes())?;
        return stream.flush();
    }
    if req.method != "GET" && req.method != "HEAD" {
        let headers = build_http_range_response_headers(405, "", 0, &ByteRange::Whole);
        stream.write_all(headers.as_bytes())?;
        return stream.flush();
    }

    let total = source.total_length();
    let range = parse_byte_range(req.range_header.as_deref(), total);
    if range == ByteRange::Unsatisfiable {
        let headers = build_http_range_response_headers(416, "", total, &range);
        stream.write_all(headers.as_bytes())?;
        return stream.flush();
    }

    let (status, start, count) = match &range {
        ByteRange::Whole => (200u16, 0u64, total),
        ByteRange::Part { start, end } => (206u16, *start, end.saturating_sub(*start) + 1),
        ByteRange::Unsatisfiable => unreachable!(),
    };

    let headers = build_http_range_response_headers(status, source.content_type(), total, &range);
    stream.write_all(headers.as_bytes())?;
    if req.method == "HEAD" {
        return stream.flush();
    }

    match source {
        RelaySource::Bytes { data, .. } => {
            let start_idx = start as usize;
            let end_idx = start_idx.saturating_add(count as usize).min(data.len());
            stream.write_all(&data[start_idx..end_idx])?;
        }
        RelaySource::File { path, .. } => {
            let mut file = std::fs::File::open(path)?;
            file.seek(SeekFrom::Start(start))?;
            let mut remaining = count;
            let mut buf = vec![0u8; STREAM_CHUNK_BYTES];
            while remaining > 0 {
                let to_read = (remaining.min(buf.len() as u64)) as usize;
                let n = file.read(&mut buf[..to_read])?;
                if n == 0 {
                    break;
                }
                stream.write_all(&buf[..n])?;
                remaining -= n as u64;
            }
        }
    }
    stream.flush()
}

// ============================================================================
// 4. Pure-Rust Lightweight HTTP/1.1 LAN Client
// ============================================================================

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpLanOptions {
    pub connect_timeout_ms: u64,
    pub read_timeout_ms: u64,
    pub max_response_bytes: usize,
}

impl Default for HttpLanOptions {
    fn default() -> Self {
        Self {
            connect_timeout_ms: 4_000,
            read_timeout_ms: 6_000,
            max_response_bytes: MAX_RESPONSE_BYTES,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpLanResponse {
    pub status: u16,
    pub headers: Vec<(String, String)>,
    pub body: Vec<u8>,
}

impl HttpLanResponse {
    pub fn header(&self, name: &str) -> Option<&str> {
        self.headers
            .iter()
            .find(|(k, _)| k.eq_ignore_ascii_case(name))
            .map(|(_, v)| v.as_str())
    }

    pub fn body_utf8(&self) -> String {
        String::from_utf8_lossy(&self.body).into_owned()
    }
}

struct ParsedHttpUrl {
    host: String,
    authority: String,
    port: u16,
    target: String,
}

fn parse_http_url(raw: &str) -> io::Result<ParsedHttpUrl> {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.chars().any(|c| c.is_control() || c.is_whitespace()) {
        return Err(io::Error::new(io::ErrorKind::InvalidInput, "Invalid URL"));
    }
    let Some((scheme, rest)) = trimmed.split_once("://") else {
        return Err(io::Error::new(
            io::ErrorKind::InvalidInput,
            "URL must include http:// scheme",
        ));
    };
    if !scheme.eq_ignore_ascii_case("http") {
        return Err(io::Error::new(
            io::ErrorKind::InvalidInput,
            "Only plain http:// LAN requests are supported",
        ));
    }
    let (authority, target) = match rest.find('/') {
        Some(idx) => (&rest[..idx], &rest[idx..]),
        None => (rest, "/"),
    };
    if authority.is_empty() || authority.contains('@') || authority.contains('\\') {
        return Err(io::Error::new(
            io::ErrorKind::InvalidInput,
            "Invalid URL authority",
        ));
    }
    if target.contains('\\') {
        return Err(io::Error::new(
            io::ErrorKind::InvalidInput,
            "Invalid URL path",
        ));
    }

    let (host, port) = if authority.starts_with('[') {
        let Some(close) = authority.find(']') else {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "Invalid IPv6 host literal",
            ));
        };
        let ipv6 = authority[..=close].to_string();
        let after = &authority[close + 1..];
        let port = if after.is_empty() {
            80
        } else if let Some(p_str) = after.strip_prefix(':') {
            p_str
                .parse::<u16>()
                .ok()
                .filter(|&p| p > 0)
                .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidInput, "Invalid port"))?
        } else {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "Invalid IPv6 authority",
            ));
        };
        (ipv6, port)
    } else if let Some((h, p_str)) = authority.rsplit_once(':') {
        let port = p_str
            .parse::<u16>()
            .ok()
            .filter(|&p| p > 0)
            .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidInput, "Invalid port"))?;
        (h.to_string(), port)
    } else {
        (authority.to_string(), 80)
    };

    if host.is_empty() {
        return Err(io::Error::new(io::ErrorKind::InvalidInput, "Missing host"));
    }

    Ok(ParsedHttpUrl {
        host,
        authority: authority.to_string(),
        port,
        target: target.to_string(),
    })
}

/// Performs a lightweight HTTP/1.1 request strictly to loopback, private, or link-local hosts.
/// Refuses plaintext HTTP to public internet addresses (including after DNS resolution).
pub fn http_lan_request(
    method: &str,
    url: &str,
    headers: &[(&str, &str)],
    body: Option<&[u8]>,
    options: &HttpLanOptions,
) -> io::Result<HttpLanResponse> {
    let clean_method = method.trim().to_ascii_uppercase();
    if clean_method.is_empty() || clean_method.bytes().any(|b| !(0x21..=0x7e).contains(&b)) {
        return Err(io::Error::new(
            io::ErrorKind::InvalidInput,
            "Invalid HTTP method",
        ));
    }

    let parsed = parse_http_url(url)?;
    let bare_host = parsed.host.trim_start_matches('[').trim_end_matches(']');
    let addrs: Vec<SocketAddr> = (bare_host, parsed.port).to_socket_addrs()?.collect();
    if addrs.is_empty() {
        return Err(io::Error::new(
            io::ErrorKind::NotFound,
            "Host did not resolve to any address",
        ));
    }
    if addrs.iter().any(|addr| !is_local_ip(addr.ip())) {
        return Err(io::Error::new(
            io::ErrorKind::PermissionDenied,
            "Plaintext HTTP is only allowed for local or private network hosts",
        ));
    }

    let connect_timeout = Duration::from_millis(options.connect_timeout_ms.clamp(100, 30_000));
    let read_timeout = Duration::from_millis(options.read_timeout_ms.clamp(100, 60_000));

    let mut last_err = None;
    let mut stream_opt = None;
    for addr in addrs {
        match TcpStream::connect_timeout(&addr, connect_timeout) {
            Ok(s) => {
                stream_opt = Some(s);
                break;
            }
            Err(e) => last_err = Some(e),
        }
    }
    let mut stream = stream_opt.ok_or_else(|| {
        last_err.unwrap_or_else(|| io::Error::new(io::ErrorKind::NotConnected, "Connect failed"))
    })?;
    stream.set_read_timeout(Some(read_timeout))?;
    stream.set_write_timeout(Some(read_timeout))?;

    let mut head = String::with_capacity(256);
    head.push_str(&format!("{clean_method} {} HTTP/1.1\r\n", parsed.target));
    head.push_str(&format!("Host: {}\r\n", parsed.authority));
    head.push_str("Connection: close\r\n");

    let mut has_content_length = false;
    for (name, value) in headers {
        if name.bytes().any(|b| b <= 0x20 || b >= 0x7f || b == b':') {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "Invalid request header name",
            ));
        }
        if value.bytes().any(|b| b == b'\r' || b == b'\n' || b == 0) {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "Invalid request header value",
            ));
        }
        if name.eq_ignore_ascii_case("content-length") {
            has_content_length = true;
        }
        head.push_str(&format!("{name}: {value}\r\n"));
    }
    if let Some(payload) = body {
        if !has_content_length {
            head.push_str(&format!("Content-Length: {}\r\n", payload.len()));
        }
    }
    head.push_str("\r\n");

    stream.write_all(head.as_bytes())?;
    if let Some(payload) = body {
        stream.write_all(payload)?;
    }
    stream.flush()?;

    let mut reader = BufReader::new(stream);
    let status_line = read_bounded_line(&mut reader, MAX_HEADER_LINE_BYTES)?;
    let status = status_line
        .split_whitespace()
        .nth(1)
        .and_then(|code| code.parse::<u16>().ok())
        .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidData, "Invalid HTTP status line"))?;

    let mut resp_headers = Vec::new();
    let mut content_length: Option<usize> = None;
    let mut chunked = false;

    loop {
        let line = read_bounded_line(&mut reader, MAX_HEADER_LINE_BYTES)?;
        if line.is_empty() {
            break;
        }
        if resp_headers.len() >= MAX_HEADERS {
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "Too many response headers",
            ));
        }
        if let Some((name, value)) = line.split_once(':') {
            let k = name.trim().to_string();
            let v = value.trim().to_string();
            if k.eq_ignore_ascii_case("content-length") {
                content_length = v.parse::<usize>().ok();
            } else if k.eq_ignore_ascii_case("transfer-encoding")
                && v.to_ascii_lowercase().contains("chunked")
            {
                chunked = true;
            }
            resp_headers.push((k, v));
        }
    }

    let resp_body = if clean_method == "HEAD" || status == 204 || status == 304 {
        Vec::new()
    } else if chunked {
        decode_chunked_body(&mut reader, options.max_response_bytes)?
    } else if let Some(len) = content_length {
        if len > options.max_response_bytes {
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "Response exceeds max_response_bytes",
            ));
        }
        let mut buf = vec![0u8; len];
        reader.read_exact(&mut buf)?;
        buf
    } else {
        read_to_end_bounded(&mut reader, options.max_response_bytes)?
    };

    Ok(HttpLanResponse {
        status,
        headers: resp_headers,
        body: resp_body,
    })
}

/// Decodes an HTTP/1.1 `Transfer-Encoding: chunked` stream with strict size bounds.
pub fn decode_chunked_body<R: BufRead>(reader: &mut R, max_bytes: usize) -> io::Result<Vec<u8>> {
    let mut out = Vec::new();
    loop {
        let size_line = read_bounded_line(reader, MAX_HEADER_LINE_BYTES)?;
        let hex = size_line.split(';').next().unwrap_or("").trim();
        let chunk_size = usize::from_str_radix(hex, 16)
            .map_err(|_| io::Error::new(io::ErrorKind::InvalidData, "Invalid chunk size"))?;
        if chunk_size == 0 {
            return Ok(out);
        }
        if chunk_size > max_bytes.saturating_sub(out.len()) {
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "Chunked response exceeds max_response_bytes",
            ));
        }
        let start = out.len();
        out.resize(start + chunk_size, 0);
        reader.read_exact(&mut out[start..start + chunk_size])?;
        // Consume trailing CRLF after each chunk.
        let _ = read_bounded_line(reader, MAX_HEADER_LINE_BYTES)?;
    }
}

fn read_bounded_line<R: BufRead>(reader: &mut R, max_bytes: usize) -> io::Result<String> {
    let mut buf = Vec::new();
    loop {
        let mut byte = [0u8; 1];
        match reader.read(&mut byte) {
            Ok(0) => {
                if buf.is_empty() {
                    return Ok(String::new());
                }
                break;
            }
            Ok(_) => {
                if byte[0] == b'\n' {
                    break;
                }
                if byte[0] != b'\r' {
                    buf.push(byte[0]);
                    if buf.len() > max_bytes {
                        return Err(io::Error::new(
                            io::ErrorKind::InvalidData,
                            "HTTP line exceeds maximum length",
                        ));
                    }
                }
            }
            Err(e) => return Err(e),
        }
    }
    Ok(String::from_utf8_lossy(&buf).into_owned())
}

fn read_to_end_bounded<R: Read>(reader: &mut R, max_bytes: usize) -> io::Result<Vec<u8>> {
    let mut out = Vec::new();
    let mut buf = [0u8; 8 * 1024];
    loop {
        let n = reader.read(&mut buf)?;
        if n == 0 {
            return Ok(out);
        }
        if n > max_bytes.saturating_sub(out.len()) {
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "Response exceeds max_response_bytes",
            ));
        }
        out.extend_from_slice(&buf[..n]);
    }
}

// ============================================================================
// Tests
// ============================================================================

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Cursor;

    #[test]
    fn local_ip_guard_accepts_private_and_rejects_public() {
        assert!(is_local_ip("127.0.0.1".parse().unwrap()));
        assert!(is_local_ip("192.168.1.42".parse().unwrap()));
        assert!(is_local_ip("10.0.0.5".parse().unwrap()));
        assert!(is_local_ip("172.16.4.1".parse().unwrap()));
        assert!(is_local_ip("169.254.1.2".parse().unwrap()));
        assert!(is_local_ip("::1".parse().unwrap()));
        assert!(is_local_ip("fe80::1".parse().unwrap()));
        assert!(is_local_ip("fd00::1234".parse().unwrap()));

        assert!(!is_local_ip("8.8.8.8".parse().unwrap()));
        assert!(!is_local_ip("1.1.1.1".parse().unwrap()));
        assert!(!is_local_ip("239.255.255.250".parse().unwrap()));
        assert!(!is_local_ip("0.0.0.0".parse().unwrap()));
    }

    #[test]
    fn ssdp_msearch_and_reply_parsing() {
        let req = String::from_utf8(build_ssdp_msearch(UPNP_RENDERER_DEVICE)).unwrap();
        assert!(req.starts_with("M-SEARCH * HTTP/1.1\r\n"));
        assert!(req.contains("HOST: 239.255.255.250:1900\r\n"));
        assert!(req.contains(UPNP_RENDERER_DEVICE));

        let reply = concat!(
            "HTTP/1.1 200 OK\r\n",
            "LOCATION: http://192.168.1.10:8080/desc.xml\r\n",
            "USN: uuid:abc-123::urn:schemas-upnp-org:device:MediaRenderer:1\r\n",
            "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n",
            "SERVER: Linux/5.15 UPnP/1.1 Dazz/1.0\r\n",
            "\r\n"
        );
        let parsed = parse_ssdp_reply(reply, "192.168.1.10".parse().unwrap()).unwrap();
        assert_eq!(parsed.location, "http://192.168.1.10:8080/desc.xml");
        assert_eq!(parsed.remote_ip, "192.168.1.10");
        assert!(parsed.usn.unwrap().contains("uuid:abc-123"));
        assert!(parsed.server.unwrap().contains("UPnP/1.1"));

        let bad = "NOTIFY * HTTP/1.1\r\nLOCATION: http://192.168.1.10/desc.xml\r\n\r\n";
        assert!(parse_ssdp_reply(bad, "192.168.1.10".parse().unwrap()).is_none());
    }

    #[test]
    fn parse_http_request_head_extracts_method_path_and_range() {
        let head = concat!(
            "GET /token123/track.flac HTTP/1.1\r\n",
            "Host: 127.0.0.1:4567\r\n",
            "range: bytes=100-199\r\n",
            "\r\n"
        );
        let req = parse_http_request_head(head).unwrap();
        assert_eq!(req.method, "GET");
        assert_eq!(req.path, "/token123/track.flac");
        assert_eq!(req.range_header.as_deref(), Some("bytes=100-199"));
    }

    #[test]
    fn parse_byte_range_handles_whole_part_suffix_and_unsatisfiable() {
        assert_eq!(parse_byte_range(None, 100), ByteRange::Whole);
        assert_eq!(
            parse_byte_range(Some("bytes=0-9"), 100),
            ByteRange::Part { start: 0, end: 9 }
        );
        assert_eq!(
            parse_byte_range(Some("bytes=50-"), 100),
            ByteRange::Part { start: 50, end: 99 }
        );
        assert_eq!(
            parse_byte_range(Some("bytes=-16"), 100),
            ByteRange::Part { start: 84, end: 99 }
        );
        assert_eq!(
            parse_byte_range(Some("bytes=-250"), 100),
            ByteRange::Part { start: 0, end: 99 }
        );
        assert_eq!(
            parse_byte_range(Some("bytes=100-120"), 100),
            ByteRange::Unsatisfiable
        );
        assert_eq!(
            parse_byte_range(Some("bytes=-0"), 100),
            ByteRange::Unsatisfiable
        );
        assert_eq!(parse_byte_range(Some("bytes=10-5"), 100), ByteRange::Whole);
        assert_eq!(
            parse_byte_range(Some("bytes=0-1, 5-6"), 100),
            ByteRange::Whole
        );
    }

    #[test]
    fn build_http_range_response_headers_formats_statuses() {
        let h200 = build_http_range_response_headers(200, "audio/flac", 4096, &ByteRange::Whole);
        assert!(h200.starts_with("HTTP/1.1 200 OK\r\n"));
        assert!(h200.contains("Content-Type: audio/flac\r\n"));
        assert!(h200.contains("Content-Length: 4096\r\n"));
        assert!(h200.contains("Accept-Ranges: bytes\r\n"));

        let h206 = build_http_range_response_headers(
            206,
            "audio/opus",
            1000,
            &ByteRange::Part {
                start: 100,
                end: 199,
            },
        );
        assert!(h206.starts_with("HTTP/1.1 206 Partial Content\r\n"));
        assert!(h206.contains("Content-Range: bytes 100-199/1000\r\n"));
        assert!(h206.contains("Content-Length: 100\r\n"));

        let h416 = build_http_range_response_headers(416, "", 1000, &ByteRange::Unsatisfiable);
        assert!(h416.starts_with("HTTP/1.1 416 Range Not Satisfiable\r\n"));
        assert!(h416.contains("Content-Range: bytes */1000\r\n"));

        let h405 = build_http_range_response_headers(405, "", 0, &ByteRange::Whole);
        assert!(h405.starts_with("HTTP/1.1 405 Method Not Allowed\r\n"));
        assert!(h405.contains("Allow: GET, HEAD, OPTIONS\r\n"));

        assert_eq!(audio_content_type_for_extension("flac"), "audio/flac");
        assert_eq!(audio_content_type_for_extension(".M4A"), "audio/mp4");
        assert_eq!(audio_content_type_for_extension("opus"), "audio/opus");
    }

    #[test]
    fn relay_server_roundtrip_get_head_range_and_token_guard() {
        let server = LocalRelayServer::start(IpAddr::V4(Ipv4Addr::LOCALHOST)).unwrap();
        let payload: Vec<u8> = (0..256).map(|i| i as u8).collect();
        let url = server.publish_bytes(payload.clone(), "audio/flac", "flac");
        let opts = HttpLanOptions::default();

        // Full GET
        let res = http_lan_request("GET", &url, &[], None, &opts).unwrap();
        assert_eq!(res.status, 200);
        assert_eq!(res.header("Content-Type"), Some("audio/flac"));
        assert_eq!(res.header("Accept-Ranges"), Some("bytes"));
        assert_eq!(res.body, payload);

        // HEAD
        let head = http_lan_request("HEAD", &url, &[], None, &opts).unwrap();
        assert_eq!(head.status, 200);
        assert_eq!(head.header("Content-Length"), Some("256"));
        assert!(head.body.is_empty());

        // Range GET (206)
        let part = http_lan_request("GET", &url, &[("Range", "bytes=10-19")], None, &opts).unwrap();
        assert_eq!(part.status, 206);
        assert_eq!(part.header("Content-Range"), Some("bytes 10-19/256"));
        assert_eq!(part.body, &payload[10..20]);

        // Suffix Range GET (206)
        let suffix = http_lan_request("GET", &url, &[("Range", "bytes=-16")], None, &opts).unwrap();
        assert_eq!(suffix.status, 206);
        assert_eq!(suffix.header("Content-Range"), Some("bytes 240-255/256"));
        assert_eq!(suffix.body, &payload[240..256]);

        // Unsatisfiable Range (416)
        let bad_range =
            http_lan_request("GET", &url, &[("Range", "bytes=500-600")], None, &opts).unwrap();
        assert_eq!(bad_range.status, 416);

        // Wrong token / traversal rejected (404)
        let bad_url = format!("http://127.0.0.1:{}/wrongtoken/track.flac", server.port());
        let not_found = http_lan_request("GET", &bad_url, &[], None, &opts).unwrap();
        assert_eq!(not_found.status, 404);

        let traversal_url = format!("http://127.0.0.1:{}/../etc/passwd", server.port());
        let traversal = http_lan_request("GET", &traversal_url, &[], None, &opts).unwrap();
        assert_eq!(traversal.status, 404);

        // Unsupported method (405)
        let method_err = http_lan_request("POST", &url, &[], Some(b"hi"), &opts).unwrap();
        assert_eq!(method_err.status, 405);

        // Revoked token returns 404
        server.revoke();
        let revoked = http_lan_request("GET", &url, &[], None, &opts).unwrap();
        assert_eq!(revoked.status, 404);

        server.close();
    }

    #[test]
    fn chunked_transfer_decoding_works_and_enforces_bound() {
        let raw = b"5\r\nHello\r\n6;ext=1\r\n World\r\n0\r\n\r\n";
        let mut cursor = Cursor::new(&raw[..]);
        let decoded = decode_chunked_body(&mut cursor, 64).unwrap();
        assert_eq!(decoded, b"Hello World");

        let mut cursor2 = Cursor::new(&raw[..]);
        let err = decode_chunked_body(&mut cursor2, 8);
        assert!(err.is_err());
    }

    #[test]
    fn http_lan_client_rejects_public_hosts_and_https() {
        let opts = HttpLanOptions::default();
        let err_public = http_lan_request("GET", "http://1.1.1.1/", &[], None, &opts);
        assert!(err_public.is_err());
        assert_eq!(
            err_public.unwrap_err().kind(),
            io::ErrorKind::PermissionDenied
        );

        let err_https = http_lan_request("GET", "https://127.0.0.1:443/", &[], None, &opts);
        assert!(err_https.is_err());
    }
}
