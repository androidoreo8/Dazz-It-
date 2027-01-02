//! Each socket carries either a confirmed QR pairing or one pinned exchange.
//! Discovery is untrusted. No profile data is sent during the pairing session.
use super::{journal, MAX_BYTES};
use snow::{Builder, HandshakeState, TransportState};
use std::fmt::Write as _;
use std::io::{ErrorKind, Read, Write};
use std::net::{IpAddr, Ipv4Addr, SocketAddr, TcpListener, TcpStream};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::{Duration, Instant};
use zeroize::Zeroizing;

const PAIR: &str = "Noise_XKpsk0_25519_ChaChaPoly_SHA256";
const KNOWN: &str = "Noise_KK_25519_ChaChaPoly_SHA256";
const PREFIX: &str = "DazzSync1:";
const LIFETIME: Duration = Duration::from_secs(120);
const CHUNK: usize = 16 * 1024;
const TAG: usize = 16;

type Key = [u8; 32];

pub(crate) fn identity() -> Option<Vec<u8>> {
    let builder = Builder::new(KNOWN.parse().ok()?);
    let keys = builder.generate_keypair().ok()?;
    let private = Zeroizing::new(keys.private);
    let mut wrapped_input = Vec::with_capacity(64);
    wrapped_input.extend_from_slice(&private);
    wrapped_input.extend_from_slice(&keys.public);
    Some(wrapped_input)
}

fn hex(bytes: &[u8]) -> String {
    let mut text = String::with_capacity(bytes.len() * 2);
    for byte in bytes {
        write!(text, "{byte:02x}").expect("writing to String");
    }
    text
}

fn decode(text: &str) -> Option<Key> {
    if text.len() != 64 || !text.bytes().all(|b| b.is_ascii_hexdigit()) {
        return None;
    }
    let mut key = [0; 32];
    for (i, byte) in key.iter_mut().enumerate() {
        *byte = u8::from_str_radix(&text[i * 2..i * 2 + 2], 16).ok()?;
    }
    Some(key)
}

struct Attempt {
    handshake: HandshakeState,
    code: Option<Zeroizing<String>>,
    pairing: bool,
    public: Key,
}

fn prepare(
    identity: Vec<u8>,
    host: bool,
    peer: Option<Vec<u8>>,
    invitation: Option<String>,
) -> Option<Attempt> {
    let identity = Zeroizing::new(identity);
    let public: Key = identity.get(32..)?.try_into().ok()?;
    let pairing = peer.is_none();
    let mut code = None;
    let mut secret = Zeroizing::new([0; 32]);
    let remote: Option<Key> = match (peer, invitation, host) {
        (Some(pin), None, _) => Some(pin.try_into().ok()?),
        (None, None, true) => {
            getrandom::fill(&mut secret[..]).ok()?;
            let mut qr = Zeroizing::new(format!("{PREFIX}{}", hex(&public)));
            for byte in secret.iter() {
                write!(&mut *qr, "{byte:02x}").ok()?;
            }
            code = Some(qr);
            None
        }
        (None, Some(text), false) => {
            let text = Zeroizing::new(text);
            let qr = text.strip_prefix(PREFIX)?;
            *secret = decode(qr.get(64..)?)?;
            Some(decode(qr.get(..64)?)?)
        }
        _ => return None,
    };
    let pattern = if pairing { PAIR } else { KNOWN };
    let mut builder = Builder::new(pattern.parse().ok()?)
        .prologue(b"dazzit/profile/v1")
        .ok()?
        .local_private_key(&identity[..32])
        .ok()?;
    if pairing {
        builder = builder.psk(0, &secret).ok()?;
    }
    if let Some(pin) = &remote {
        if pin == &public {
            return None;
        }
        builder = builder.remote_public_key(pin).ok()?;
    }
    let handshake = if host {
        builder.build_responder()
    } else {
        builder.build_initiator()
    }
    .ok()?;
    Some(Attempt {
        handshake,
        code,
        pairing,
        public,
    })
}

fn private(text: &str) -> Option<Ipv4Addr> {
    let ip: Ipv4Addr = text.parse().ok()?;
    ip.is_private().then_some(ip)
}

enum Route {
    Host(TcpListener),
    Client(SocketAddr),
}

struct Pending {
    attempt: Attempt,
    route: Route,
    local: Ipv4Addr,
}

struct Channel {
    stream: TcpStream,
    cipher: TransportState,
    pairing: bool,
    host: bool,
}

#[derive(Default)]
struct State {
    pending: Option<Pending>,
    channel: Option<Channel>,
}

pub(crate) struct Endpoint {
    state: Mutex<State>,
    cancelled: AtomicBool,
    expires: Instant,
    port: u16,
}

// Throttle both QR generation and scanning across recreated screens. The
// issuer consumes the entire invitation on the first connection attempt.
static LAST_PAIR: Mutex<Option<Instant>> = Mutex::new(None);

fn allow(last: &mut Option<Instant>, now: Instant) -> bool {
    if last.is_some_and(|t| now.duration_since(t) < Duration::from_secs(5)) {
        return false;
    }
    *last = Some(now);
    true
}

fn endpoint(pending: Pending, port: u16) -> Option<Endpoint> {
    let now = Instant::now();
    if pending.attempt.pairing {
        let mut last = LAST_PAIR.lock().ok()?;
        if !allow(&mut last, now) {
            return None;
        }
    }
    Some(Endpoint {
        state: Mutex::new(State {
            pending: Some(pending),
            channel: None,
        }),
        cancelled: AtomicBool::new(false),
        expires: now + LIFETIME,
        port,
    })
}

pub(crate) fn listen(identity: Vec<u8>, local: &str, peer: Option<Vec<u8>>) -> Option<Endpoint> {
    let attempt = prepare(identity, true, peer, None)?;
    let local = private(local)?;
    let socket = TcpListener::bind((local, 0)).ok()?;
    let port = socket.local_addr().ok()?.port();
    socket.set_nonblocking(true).ok()?;
    let pending = Pending {
        attempt,
        route: Route::Host(socket),
        local,
    };
    endpoint(pending, port)
}

pub(crate) fn connect(
    identity: Vec<u8>,
    local: &str,
    address: &str,
    port: u16,
    peer: Option<Vec<u8>>,
    invitation: Option<String>,
) -> Option<Endpoint> {
    let attempt = prepare(identity, false, peer, invitation)?;
    let local = private(local)?;
    let remote = private(address)?;
    if local == remote || port == 0 {
        return None;
    }
    let pending = Pending {
        attempt,
        route: Route::Client(SocketAddr::from((remote, port))),
        local,
    };
    endpoint(pending, port)
}

impl Endpoint {
    pub(crate) fn port(&self) -> u16 {
        self.port
    }

    pub(crate) fn invitation(&self) -> Option<String> {
        let mut state = self.state.lock().ok()?;
        self.live()?;
        let qr = state.pending.as_mut()?.attempt.code.take()?;
        Some(qr.to_string())
    }

    fn live(&self) -> Option<()> {
        (!self.cancelled.load(Ordering::Acquire) && Instant::now() < self.expires).then_some(())
    }

    pub(crate) fn cancel(&self) {
        self.cancelled.store(true, Ordering::Release);
        if let Ok(mut state) = self.state.try_lock() {
            *state = State::default();
        }
    }

    fn open(&self, route: Route, local: Ipv4Addr) -> Option<TcpStream> {
        let stream = match route {
            Route::Host(listener) => loop {
                self.live()?;
                match listener.accept() {
                    Ok((stream, _)) => break stream,
                    Err(e) if e.kind() == ErrorKind::WouldBlock => {
                        std::thread::sleep(Duration::from_millis(40));
                    }
                    Err(_) => return None,
                }
            },
            Route::Client(addr) => {
                TcpStream::connect_timeout(&addr, Duration::from_secs(5)).ok()?
            }
        };
        let IpAddr::V4(peer) = stream.peer_addr().ok()?.ip() else {
            return None;
        };
        if !peer.is_private() || peer == local || stream.local_addr().ok()?.ip() != local {
            return None;
        }
        let timeout = Some(Duration::from_millis(500));
        stream.set_read_timeout(timeout).ok()?;
        stream.set_write_timeout(timeout).ok()?;
        stream.set_nodelay(true).ok()?;
        Some(stream)
    }

    pub(crate) fn authenticate(&self) -> Option<String> {
        let mut state = self.state.lock().ok()?;
        let pending = state.pending.take()?;
        self.live()?;
        let host = matches!(pending.route, Route::Host(_));
        let stream = self.open(pending.route, pending.local)?;
        let (channel, comparison) = handshake(self, pending.attempt, stream, host)?;
        self.live()?;
        state.channel = Some(channel);
        Some(comparison)
    }

    // The platform invokes this only after comparing the transcript on both
    // devices. Each side must also receive the other's encrypted approval.
    pub(crate) fn confirm(&self) -> Option<Vec<u8>> {
        let mut channel = self.state.lock().ok()?.channel.take()?;
        if !channel.pairing {
            return None;
        }
        channel.send(self, b"confirm-v1")?;
        if channel.receive(self, 10)? != b"confirm-v1" {
            return None;
        }
        self.live()?;
        Some(channel.cipher.get_remote_static()?.to_vec())
    }

    pub(crate) fn exchange(&self, profile: &str) -> Option<String> {
        let mut channel = self.state.lock().ok()?.channel.take()?;
        if channel.pairing {
            return None;
        }
        journal(profile)?;
        // Validate both frames here. Merge against the latest local snapshot
        // after the socket closes, so oversized unions are not network errors.
        let incoming = if channel.host {
            let incoming = journal(&channel.read_profile(self)?)?;
            channel.write_profile(self, profile)?;
            incoming
        } else {
            channel.write_profile(self, profile)?;
            journal(&channel.read_profile(self)?)?
        };
        self.live()?;
        serde_json::to_string(&incoming).ok()
    }
}

fn handshake(
    endpoint: &Endpoint,
    attempt: Attempt,
    mut stream: TcpStream,
    host: bool,
) -> Option<(Channel, String)> {
    let mut noise = attempt.handshake;
    let mut buf = [0; 256];
    while !noise.is_handshake_finished() {
        if noise.is_my_turn() {
            let n = noise.write_message(&[], &mut buf).ok()?;
            write_frame(endpoint, &mut stream, &buf[..n])?;
        } else {
            let message = read_frame(endpoint, &mut stream, buf.len())?;
            if noise.read_message(&message, &mut buf).ok()? != 0 {
                return None;
            }
        }
    }
    if noise.get_remote_static()? == attempt.public {
        return None;
    }
    let comparison = hex(noise.get_handshake_hash().get(..6)?);
    let channel = Channel {
        stream,
        cipher: noise.into_transport_mode().ok()?,
        pairing: attempt.pairing,
        host,
    };
    Some((channel, comparison))
}

fn read_exact(endpoint: &Endpoint, stream: &mut TcpStream, mut data: &mut [u8]) -> Option<()> {
    while !data.is_empty() {
        endpoint.live()?;
        match stream.read(data) {
            Ok(0) => return None,
            Ok(n) => data = &mut data[n..],
            Err(e) if matches!(e.kind(), ErrorKind::TimedOut | ErrorKind::WouldBlock) => {}
            Err(_) => return None,
        }
    }
    Some(())
}

fn read_frame(endpoint: &Endpoint, stream: &mut TcpStream, max: usize) -> Option<Vec<u8>> {
    let mut header = [0; 2];
    read_exact(endpoint, stream, &mut header)?;
    let size = usize::from(u16::from_be_bytes(header));
    if size == 0 || size > max {
        return None;
    }
    let mut frame = vec![0; size];
    read_exact(endpoint, stream, &mut frame)?;
    Some(frame)
}

fn write_frame(endpoint: &Endpoint, stream: &mut TcpStream, data: &[u8]) -> Option<()> {
    endpoint.live()?;
    let size = u16::try_from(data.len()).ok()?;
    stream.write_all(&size.to_be_bytes()).ok()?;
    let mut remaining = data;
    while !remaining.is_empty() {
        endpoint.live()?;
        let sent = stream.write(remaining).ok()?;
        if sent == 0 {
            return None;
        }
        remaining = &remaining[sent..];
    }
    Some(())
}

impl Channel {
    fn send(&mut self, endpoint: &Endpoint, plain: &[u8]) -> Option<()> {
        let mut frame = vec![0; plain.len() + TAG];
        let n = self.cipher.write_message(plain, &mut frame).ok()?;
        write_frame(endpoint, &mut self.stream, &frame[..n])
    }

    fn receive(&mut self, endpoint: &Endpoint, expected: usize) -> Option<Vec<u8>> {
        let frame = read_frame(endpoint, &mut self.stream, expected + TAG)?;
        if frame.len() != expected + TAG {
            return None;
        }
        let mut plain = vec![0; expected];
        let n = self.cipher.read_message(&frame, &mut plain).ok()?;
        (n == expected).then_some(plain)
    }

    fn write_profile(&mut self, endpoint: &Endpoint, text: &str) -> Option<()> {
        let size = u32::try_from(text.len()).ok()?;
        self.send(endpoint, &size.to_be_bytes())?;
        for chunk in text.as_bytes().chunks(CHUNK) {
            self.send(endpoint, chunk)?;
        }
        Some(())
    }

    fn read_profile(&mut self, endpoint: &Endpoint) -> Option<String> {
        let size = u32::from_be_bytes(self.receive(endpoint, 4)?.try_into().ok()?) as usize;
        if size == 0 || size > MAX_BYTES {
            return None;
        }
        let mut text = Vec::with_capacity(size);
        while text.len() < size {
            text.extend(self.receive(endpoint, CHUNK.min(size - text.len()))?);
        }
        String::from_utf8(text).ok()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn blank() -> Endpoint {
        Endpoint {
            state: Mutex::new(State::default()),
            cancelled: AtomicBool::new(false),
            expires: Instant::now() + LIFETIME,
            port: 0,
        }
    }

    fn setup(attempt: Attempt, socket: TcpStream, host: bool) -> Option<(Endpoint, String)> {
        let end = blank();
        let timeout = Some(Duration::from_secs(3));
        socket.set_read_timeout(timeout).unwrap();
        socket.set_write_timeout(timeout).unwrap();
        let (channel, code) = handshake(&end, attempt, socket, host)?;
        end.state.lock().unwrap().channel = Some(channel);
        Some((end, code))
    }

    fn join(a: Attempt, b: Attempt) -> Option<(Endpoint, Endpoint)> {
        let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).unwrap();
        let client = TcpStream::connect(listener.local_addr().unwrap()).unwrap();
        let (server, _) = listener.accept().unwrap();
        let handle = std::thread::spawn(move || setup(a, server, true));
        let right = setup(b, client, false);
        let (left, code) = handle.join().unwrap()?;
        let (right, other) = right?;
        assert_eq!(code, other);
        Some((left, right))
    }

    #[test]
    fn one_qr_two_confirmations_then_pinned_chunked_exchange() {
        let a = identity().unwrap();
        let b = identity().unwrap();
        let mut host = prepare(a.clone(), true, None, None).unwrap();
        let qr = host.code.take().unwrap().to_string();
        let client = prepare(b.clone(), false, None, Some(qr)).unwrap();
        let (left, right) = join(host, client).unwrap();
        let handle = std::thread::spawn(move || {
            let pin = left.confirm().unwrap();
            assert!(left.confirm().is_none());
            pin
        });
        let pin_a = right.confirm().unwrap();
        let pin_b = handle.join().unwrap();
        assert_eq!(pin_a, a[32..]);
        assert_eq!(pin_b, b[32..]);

        let host = prepare(a, true, Some(pin_b), None).unwrap();
        let client = prepare(b, false, Some(pin_a), None).unwrap();
        let (left, right) = join(host, client).unwrap();
        let empty = r#"{"formatVersion":1,"changes":{}}"#;
        let other = r#"{"changes":{},"formatVersion":1,"revision":2}"#;
        let profile = format!("{}{other}", " ".repeat(CHUNK));
        let handle = std::thread::spawn(move || left.exchange(&profile));
        let result = right.exchange(empty).unwrap();
        assert_eq!(journal(&handle.join().unwrap().unwrap()), journal(empty));
        assert_eq!(journal(&result), journal(other));
        assert!(right.exchange(empty).is_none());
    }

    #[test]
    fn wrong_secret_or_pin_cannot_pair() {
        let a = identity().unwrap();
        let b = identity().unwrap();
        let host = prepare(a.clone(), true, None, None).unwrap();
        let qr = format!("{PREFIX}{}{}", hex(&a[32..]), "00".repeat(32));
        let client = prepare(b.clone(), false, None, Some(qr)).unwrap();
        assert!(join(host, client).is_none());
        let wrong = identity().unwrap()[32..].to_vec();
        let host = prepare(a.clone(), true, Some(wrong), None);
        let client = prepare(b, false, Some(a[32..].to_vec()), None);
        assert!(join(host.unwrap(), client.unwrap()).is_none());
    }

    #[test]
    fn throttle_expiry_and_cancel() {
        let mut last = None;
        let now = Instant::now();
        assert!(allow(&mut last, now));
        assert!(!allow(&mut last, now));
        assert!(allow(&mut last, now + Duration::from_secs(5)));
        let mut end = blank();
        end.expires = now;
        assert!(end.live().is_none());
        let end = blank();
        end.cancel();
        assert!(end.live().is_none());
        assert!(private("203.0.113.1").is_none());
    }
}
