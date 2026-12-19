//! Strict network sandboxing, manifest validation, SSRF protection, and redirect
//! enforcement for third-party Web Modules.
//!
//! Deterministic security guardrails shared across Rust tests and Kotlin
//! (`ModuleUrlGuard` / `ModuleNetworkInterceptor`).

use crate::api::{
    ModuleBlockCode, ModuleRedirectDecision, ModuleRedirectRequest, ModuleSandboxPolicy,
    ModuleUrlDecision, WebModuleManifestParsed, WebModuleResourcesParsed,
};

const SAFE_CROSS_ORIGIN_HEADERS: &[&str] = &["accept", "user-agent", "range"];

/// Maximum allowed Web Module `manifest.json` size (256 KiB).
pub const MAX_MANIFEST_BYTES: usize = 256 * 1024;
/// Maximum allowed response payload size per Web Module request (8 MiB).
pub const MAX_MODULE_PAYLOAD_BYTES: usize = 8 * 1024 * 1024;
/// Maximum wall-clock timeout per Web Module request (12 seconds).
pub const MAX_MODULE_TIMEOUT_MS: u64 = 12_000;

const SENSITIVE_TOKEN_HEADERS: &[&str] = &[
    "authorization",
    "cookie",
    "set-cookie",
    "proxy-authorization",
    "x-auth-token",
    "client-token",
    "x-api-key",
];

/// Strips credential, cookie, and stored-token headers so Web Modules can never
/// read or exfiltrate host-app authentication tokens.
pub fn strip_sensitive_module_headers(header_names: &[String]) -> Vec<String> {
    header_names
        .iter()
        .filter(|name| {
            let lower = name.trim().to_ascii_lowercase();
            !SENSITIVE_TOKEN_HEADERS.contains(&lower.as_str())
        })
        .cloned()
        .collect()
}

/// Normalizes a hostname by stripping optional `[...]` brackets around IPv6
/// literals and lowercasing ASCII letters.
pub fn normalize_host(host: &str) -> String {
    let trimmed = host.trim();
    let unbracketed = if trimmed.starts_with('[') && trimmed.ends_with(']') && trimmed.len() >= 2 {
        &trimmed[1..trimmed.len() - 1]
    } else {
        trimmed
    };
    unbracketed.to_ascii_lowercase()
}

/// Validates one entry in `manifest.json` `"domains"`.
///
/// Only exact lowercase HTTPS hostnames are accepted.
/// Rejects paths, ports, schemes, queries, fragments, userinfo, uppercase characters,
/// IPv4/IPv6 literals, and wildcards (e.g. `*.example.com`).
pub fn validate_declared_domain(raw: &str) -> Result<String, String> {
    if raw.is_empty() {
        return Err("declared domain cannot be empty".to_string());
    }
    if raw != raw.trim() || raw.bytes().any(|b| b.is_ascii_whitespace()) {
        return Err(format!("declared domain '{raw}' contains whitespace"));
    }
    if raw.len() > 253 {
        return Err(format!("declared domain '{raw}' exceeds 253 characters"));
    }
    if raw.contains('*') {
        return Err(format!(
            "wildcard domain '{raw}' is not allowed; declare exact hostnames"
        ));
    }
    if raw.contains("://")
        || raw.contains('/')
        || raw.contains('\\')
        || raw.contains('?')
        || raw.contains('#')
        || raw.contains('@')
        || raw.contains(':')
        || raw.contains('[')
        || raw.contains(']')
    {
        return Err(format!(
            "declared domain '{raw}' must be a bare hostname without scheme, port, path, or IPv6 brackets"
        ));
    }
    if raw.bytes().any(|b| b.is_ascii_uppercase()) {
        return Err(format!(
            "declared domain '{raw}' must be strictly lowercase"
        ));
    }
    if parse_ipv4(raw).is_some() {
        return Err(format!(
            "IP literal '{raw}' is not allowed in declared domains"
        ));
    }
    if raw.starts_with('.') || raw.ends_with('.') || raw.contains("..") {
        return Err(format!("declared domain '{raw}' has invalid dot placement"));
    }
    if !raw.contains('.') {
        return Err(format!(
            "declared domain '{raw}' must be a qualified hostname"
        ));
    }
    let labels: Vec<&str> = raw.split('.').collect();
    for label in &labels {
        if label.is_empty() || label.len() > 63 {
            return Err(format!("declared domain '{raw}' has invalid label length"));
        }
        if label.starts_with('-') || label.ends_with('-') {
            return Err(format!(
                "declared domain '{raw}' label cannot start or end with '-'"
            ));
        }
        if !label
            .bytes()
            .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-')
        {
            return Err(format!(
                "declared domain '{raw}' contains unsupported characters"
            ));
        }
    }
    if let Some(tld) = labels.last() {
        if tld.bytes().all(|b| b.is_ascii_digit()) {
            return Err(format!(
                "IP literal or numeric TLD '{raw}' is not allowed in declared domains"
            ));
        }
    }
    Ok(raw.to_string())
}

/// Parses and validates a Web Module `manifest.json` document along with its origin URL.
pub fn parse_and_validate_manifest(
    manifest_json: &str,
    origin_url: &str,
) -> Result<WebModuleManifestParsed, String> {
    if manifest_json.len() > MAX_MANIFEST_BYTES {
        return Err(format!(
            "manifest exceeds maximum size limit of {MAX_MANIFEST_BYTES} bytes"
        ));
    }
    let parsed_origin = parse_http_url(origin_url)
        .ok_or_else(|| "origin URL must be a valid HTTP(S) URL".to_string())?;
    let origin_host = normalize_host(&parsed_origin.host);

    let root = parse_json(manifest_json)?;
    let obj = match root {
        JsonValue::Object(entries) => entries,
        _ => return Err("manifest root must be a JSON object".to_string()),
    };

    let id = find_required_non_empty_string(&obj, "id")?;
    let name = find_required_non_empty_string(&obj, "name")?;
    let version = find_optional_string(&obj, "version")?.unwrap_or_else(|| "1.0.0".to_string());

    let resources = parse_resources(&obj)?;

    let (has_declared_domains, domains) = match find_field(&obj, "domains") {
        None | Some(JsonValue::Null) => (false, Vec::new()),
        Some(JsonValue::Array(items)) => {
            let mut validated = Vec::with_capacity(items.len());
            for item in items {
                match item {
                    JsonValue::String(raw_domain) => {
                        let clean = validate_declared_domain(raw_domain)?;
                        if !validated.contains(&clean) {
                            validated.push(clean);
                        }
                    }
                    _ => {
                        return Err(
                            "manifest 'domains' array must contain only hostname strings"
                                .to_string(),
                        );
                    }
                }
            }
            (true, validated)
        }
        Some(_) => {
            return Err("manifest 'domains' field must be an array of hostnames".to_string());
        }
    };

    Ok(WebModuleManifestParsed {
        id,
        name,
        version,
        origin_host,
        resources,
        has_declared_domains,
        domains,
    })
}

/// Evaluates whether `target_url` is permitted for a module under `policy`.
///
/// `resolved_ips` supplies optional DNS resolution answers for `target_url`'s host so
/// private/loopback/link-local/RFC1918 targets can be blocked even behind DNS names.
pub fn evaluate_module_url(
    policy: &ModuleSandboxPolicy,
    target_url: &str,
    resolved_ips: &[String],
    is_redirect_from_https: bool,
) -> ModuleUrlDecision {
    let normalized_origin = normalize_host(&policy.origin_host);
    let parsed = match parse_url_parts(target_url) {
        Some(p) => p,
        None => {
            if let Some(scheme) = extract_unsupported_scheme(target_url) {
                return blocked_url(
                    &scheme,
                    "",
                    "",
                    ModuleBlockCode::UnsupportedScheme,
                    format!("Unsupported scheme '{scheme}' blocked"),
                );
            }
            return blocked_url(
                "",
                "",
                "",
                ModuleBlockCode::InvalidUrl,
                "Malformed URL rejected by module sandbox",
            );
        }
    };

    let host = normalize_host(&parsed.host);
    let path = if parsed.path.is_empty() {
        "/".to_string()
    } else {
        parsed.path.clone()
    };

    if parsed.has_userinfo {
        return blocked_url(
            &parsed.scheme,
            &host,
            &path,
            ModuleBlockCode::InvalidUrl,
            "URLs with embedded userinfo are blocked",
        );
    }

    if parsed.scheme != "https" && parsed.scheme != "http" {
        return blocked_url(
            &parsed.scheme,
            &host,
            &path,
            ModuleBlockCode::UnsupportedScheme,
            format!("Unsupported scheme '{}' blocked", parsed.scheme),
        );
    }

    if is_redirect_from_https && parsed.scheme == "http" {
        return blocked_url(
            &parsed.scheme,
            &host,
            &path,
            ModuleBlockCode::HttpsDowngrade,
            "HTTPS to HTTP redirect downgrade blocked",
        );
    }

    let host_ssrf_reason = classify_ssrf_host(&host);
    let dns_ssrf_reason = resolved_ips.iter().find_map(|ip| classify_ssrf_host(ip));
    let is_local_literal = host_ssrf_reason.is_some();
    let is_local_dns_for_local_domain = dns_ssrf_reason.is_some()
        && (is_local_literal || host == "localhost" || host.ends_with(".local"));

    // Detect DNS rebinding where a public-looking hostname resolves to a private/loopback IP.
    if dns_ssrf_reason.is_some() && !is_local_literal && !is_local_dns_for_local_domain {
        let reason = dns_ssrf_reason.unwrap_or("private/loopback DNS IP");
        return blocked_url(
            &parsed.scheme,
            &host,
            &path,
            ModuleBlockCode::SsrfBlocked,
            format!("DNS SSRF protection blocked resolution to {reason}"),
        );
    }

    let ssrf_reason = host_ssrf_reason.or(dns_ssrf_reason);
    if let Some(reason) = ssrf_reason {
        if !policy.allow_local_http {
            return blocked_url(
                &parsed.scheme,
                &host,
                &path,
                ModuleBlockCode::SsrfBlocked,
                format!("SSRF protection blocked {reason}"),
            );
        }
    }

    if parsed.scheme == "http" {
        if ssrf_reason.is_none() {
            return blocked_url(
                &parsed.scheme,
                &host,
                &path,
                ModuleBlockCode::HttpsRequired,
                "Plaintext HTTP is blocked for public hosts; HTTPS is required",
            );
        }
        if !policy.allow_local_http {
            return blocked_url(
                &parsed.scheme,
                &host,
                &path,
                ModuleBlockCode::HttpsRequired,
                "Local HTTP is disabled in Security & Privacy settings",
            );
        }
    }

    // Exact host allowlist matching only (never permit subdomains unless explicitly listed).
    let host_allowed = host == normalized_origin
        || if policy.has_declared_domains {
            policy
                .declared_domains
                .iter()
                .any(|d| normalize_host(d) == host)
        } else {
            policy
                .user_approved_hosts
                .iter()
                .any(|h| normalize_host(h) == host)
        };

    if !host_allowed {
        let reason = if policy.has_declared_domains {
            format!("Host '{host}' is not listed in module manifest domains")
        } else {
            format!("Host '{host}' is not approved in module Allowed Websites")
        };
        return blocked_url(
            &parsed.scheme,
            &host,
            &path,
            ModuleBlockCode::HostNotAllowlisted,
            reason,
        );
    }

    ModuleUrlDecision {
        allowed: true,
        scheme: parsed.scheme,
        host,
        path,
        effective_port: parsed.effective_port,
        block_code: ModuleBlockCode::None,
        reason: "Allowed by module policy".to_string(),
    }
}

/// Evaluates an HTTP redirect hop (`301`/`302`/`303`/`307`/`308`) with downgrade protection,
/// host allowlist enforcement, cross-origin header sanitization, and body-forwarding refusal.
pub fn evaluate_redirect(req: &ModuleRedirectRequest) -> ModuleRedirectDecision {
    if !matches!(req.status_code, 301 | 302 | 303 | 307 | 308) {
        return ModuleRedirectDecision {
            allowed: false,
            resolved_url: String::new(),
            host: String::new(),
            path: String::new(),
            cross_origin: false,
            next_method: req.original_method.to_ascii_uppercase(),
            drop_request_body: false,
            retained_headers: req.header_names.clone(),
            block_code: ModuleBlockCode::InvalidUrl,
            reason: format!("HTTP {} is not a redirect status", req.status_code),
        };
    }

    let orig = match parse_http_url(&req.original_url) {
        Some(p) => p,
        None => {
            return ModuleRedirectDecision {
                allowed: false,
                resolved_url: String::new(),
                host: String::new(),
                path: String::new(),
                cross_origin: false,
                next_method: req.original_method.to_ascii_uppercase(),
                drop_request_body: true,
                retained_headers: Vec::new(),
                block_code: ModuleBlockCode::InvalidUrl,
                reason: "Invalid original URL".to_string(),
            };
        }
    };

    let resolved_url = match resolve_redirect_location(&orig, &req.location_header) {
        Some(u) => u,
        None => {
            return ModuleRedirectDecision {
                allowed: false,
                resolved_url: String::new(),
                host: String::new(),
                path: String::new(),
                cross_origin: false,
                next_method: req.original_method.to_ascii_uppercase(),
                drop_request_body: true,
                retained_headers: Vec::new(),
                block_code: ModuleBlockCode::InvalidUrl,
                reason: "Invalid or missing redirect Location header".to_string(),
            };
        }
    };

    let url_decision = evaluate_module_url(
        &req.policy,
        &resolved_url,
        &req.resolved_target_ips,
        orig.scheme == "https",
    );

    let orig_host = normalize_host(&orig.host);
    let cross_origin = orig.scheme != url_decision.scheme
        || orig_host != url_decision.host
        || orig.effective_port != url_decision.effective_port;

    if !url_decision.allowed {
        return ModuleRedirectDecision {
            allowed: false,
            resolved_url,
            host: url_decision.host,
            path: url_decision.path,
            cross_origin,
            next_method: req.original_method.to_ascii_uppercase(),
            drop_request_body: true,
            retained_headers: Vec::new(),
            block_code: url_decision.block_code,
            reason: url_decision.reason,
        };
    }

    let orig_method_upper = req.original_method.trim().to_ascii_uppercase();
    if cross_origin {
        let retained: Vec<String> = req
            .header_names
            .iter()
            .filter(|name| {
                let lower = name.trim().to_ascii_lowercase();
                SAFE_CROSS_ORIGIN_HEADERS.contains(&lower.as_str())
            })
            .cloned()
            .collect();

        if req.status_code == 303 {
            return ModuleRedirectDecision {
                allowed: true,
                resolved_url,
                host: url_decision.host,
                path: url_decision.path,
                cross_origin: true,
                next_method: "GET".to_string(),
                drop_request_body: true,
                retained_headers: retained,
                block_code: ModuleBlockCode::None,
                reason: "Cross-origin 303 converted to GET with stripped headers".to_string(),
            };
        }

        if req.has_request_body || (orig_method_upper != "GET" && orig_method_upper != "HEAD") {
            return ModuleRedirectDecision {
                allowed: false,
                resolved_url,
                host: url_decision.host,
                path: url_decision.path,
                cross_origin: true,
                next_method: orig_method_upper,
                drop_request_body: true,
                retained_headers: retained,
                block_code: ModuleBlockCode::CrossOriginBodyRefused,
                reason: "Cross-origin redirect refused to forward request body".to_string(),
            };
        }

        ModuleRedirectDecision {
            allowed: true,
            resolved_url,
            host: url_decision.host,
            path: url_decision.path,
            cross_origin: true,
            next_method: orig_method_upper,
            drop_request_body: true,
            retained_headers: retained,
            block_code: ModuleBlockCode::None,
            reason: "Cross-origin redirect allowed with sanitized headers".to_string(),
        }
    } else {
        let next_method = if req.status_code == 303
            || ((req.status_code == 301 || req.status_code == 302) && orig_method_upper == "POST")
        {
            "GET".to_string()
        } else {
            orig_method_upper
        };
        let drop_body = next_method == "GET" || next_method == "HEAD";
        ModuleRedirectDecision {
            allowed: true,
            resolved_url,
            host: url_decision.host,
            path: url_decision.path,
            cross_origin: false,
            next_method,
            drop_request_body: drop_body,
            retained_headers: req.header_names.clone(),
            block_code: ModuleBlockCode::None,
            reason: "Same-origin redirect allowed".to_string(),
        }
    }
}

/// Checks whether a host string or IP literal points to localhost, loopback,
/// link-local, RFC1918 private, or reserved IPv4/IPv6 ranges.
pub fn classify_ssrf_host(raw: &str) -> Option<&'static str> {
    let host = normalize_host(raw);
    let host_no_zone = host.split('%').next().unwrap_or(&host);
    if host_no_zone == "localhost"
        || host_no_zone == "localhost.localdomain"
        || host_no_zone.ends_with(".localhost")
    {
        return Some("localhost loopback hostname");
    }

    if let Some(ip4) = parse_ipv4(host_no_zone) {
        return classify_ipv4(ip4);
    }

    if let Some(ip6) = parse_ipv6(host_no_zone) {
        return classify_ipv6(ip6);
    }

    None
}

fn blocked_url(
    scheme: &str,
    host: &str,
    path: &str,
    block_code: ModuleBlockCode,
    reason: impl Into<String>,
) -> ModuleUrlDecision {
    ModuleUrlDecision {
        allowed: false,
        scheme: scheme.to_string(),
        host: host.to_string(),
        path: path.to_string(),
        effective_port: 0,
        block_code,
        reason: reason.into(),
    }
}

fn classify_ipv4(ip: [u8; 4]) -> Option<&'static str> {
    let [a, b, _, _] = ip;
    if a == 0 {
        Some("unspecified IPv4 range (0.0.0.0/8)")
    } else if a == 127 {
        Some("loopback IPv4 range (127.0.0.0/8)")
    } else if a == 10 {
        Some("RFC1918 private IPv4 range (10.0.0.0/8)")
    } else if a == 172 && (16..=31).contains(&b) {
        Some("RFC1918 private IPv4 range (172.16.0.0/12)")
    } else if a == 192 && b == 168 {
        Some("RFC1918 private IPv4 range (192.168.0.0/16)")
    } else if a == 169 && b == 254 {
        Some("link-local IPv4 range (169.254.0.0/16)")
    } else if a == 100 && (64..=127).contains(&b) {
        Some("CGNAT shared IPv4 range (100.64.0.0/10)")
    } else {
        None
    }
}

fn classify_ipv6(bytes: [u8; 16]) -> Option<&'static str> {
    if bytes == [0u8; 16] {
        return Some("unspecified IPv6 address (::)");
    }
    if bytes[..15].iter().all(|&b| b == 0) && bytes[15] == 1 {
        return Some("loopback IPv6 address (::1)");
    }
    if (bytes[0] & 0xfe) == 0xfc {
        return Some("unique-local IPv6 range (fc00::/7)");
    }
    if bytes[0] == 0xfe && (bytes[1] & 0xc0) == 0x80 {
        return Some("link-local IPv6 range (fe80::/10)");
    }
    if bytes[0] == 0xff {
        return Some("multicast IPv6 range (ff00::/8)");
    }
    // IPv4-mapped (::ffff:a.b.c.d) or IPv4-compatible (::a.b.c.d)
    let is_v4_mapped =
        bytes[..10].iter().all(|&b| b == 0) && bytes[10] == 0xff && bytes[11] == 0xff;
    let is_v4_compat = bytes[..12].iter().all(|&b| b == 0);
    if is_v4_mapped || is_v4_compat {
        let embedded = [bytes[12], bytes[13], bytes[14], bytes[15]];
        if let Some(reason) = classify_ipv4(embedded) {
            return Some(reason);
        }
    }
    None
}

fn parse_ipv4(input: &str) -> Option<[u8; 4]> {
    let mut parts = input.split('.');
    let mut out = [0u8; 4];
    for slot in &mut out {
        let seg = parts.next()?;
        if seg.is_empty() || seg.len() > 3 || !seg.bytes().all(|b| b.is_ascii_digit()) {
            return None;
        }
        if seg.len() > 1 && seg.starts_with('0') {
            return None;
        }
        *slot = seg.parse::<u8>().ok()?;
    }
    if parts.next().is_some() {
        return None;
    }
    Some(out)
}

fn parse_ipv6(input: &str) -> Option<[u8; 16]> {
    if !input.contains(':') {
        return None;
    }
    let halves: Vec<&str> = input.split("::").collect();
    if halves.len() > 2 {
        return None;
    }

    let left_groups = if halves[0].is_empty() {
        Vec::new()
    } else {
        parse_ipv6_side(halves[0], halves.len() == 1)?
    };
    let right_groups = if halves.len() == 2 && !halves[1].is_empty() {
        parse_ipv6_side(halves[1], true)?
    } else {
        Vec::new()
    };

    let total_groups = left_groups.len() + right_groups.len();
    let mut groups = Vec::with_capacity(8);
    if halves.len() == 2 {
        if total_groups > 8 {
            return None;
        }
        groups.extend_from_slice(&left_groups);
        groups.resize(8 - right_groups.len(), 0u16);
        groups.extend_from_slice(&right_groups);
    } else {
        if total_groups != 8 {
            return None;
        }
        groups.extend_from_slice(&left_groups);
    }

    let mut out = [0u8; 16];
    for (idx, word) in groups.iter().enumerate() {
        let be = word.to_be_bytes();
        out[idx * 2] = be[0];
        out[idx * 2 + 1] = be[1];
    }
    Some(out)
}

fn parse_ipv6_side(side: &str, allow_trailing_v4: bool) -> Option<Vec<u16>> {
    let tokens: Vec<&str> = side.split(':').collect();
    let mut out = Vec::new();
    for (idx, token) in tokens.iter().enumerate() {
        if token.is_empty() {
            return None;
        }
        if idx == tokens.len() - 1 && allow_trailing_v4 && token.contains('.') {
            let v4 = parse_ipv4(token)?;
            out.push(u16::from_be_bytes([v4[0], v4[1]]));
            out.push(u16::from_be_bytes([v4[2], v4[3]]));
        } else {
            if token.len() > 4 || !token.bytes().all(|b| b.is_ascii_hexdigit()) {
                return None;
            }
            out.push(u16::from_str_radix(token, 16).ok()?);
        }
    }
    Some(out)
}

#[derive(Debug, Clone)]
struct ParsedUrl {
    scheme: String,
    host: String,
    effective_port: u16,
    path: String,
    has_userinfo: bool,
}

fn parse_http_url(url: &str) -> Option<ParsedUrl> {
    let parsed = parse_url_parts(url)?;
    if parsed.has_userinfo || (parsed.scheme != "https" && parsed.scheme != "http") {
        return None;
    }
    Some(parsed)
}

fn extract_unsupported_scheme(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.bytes().any(|b| b.is_ascii_control()) {
        return None;
    }
    let scheme_end = trimmed.find("://")?;
    let scheme = trimmed[..scheme_end].to_ascii_lowercase();
    let valid = !scheme.is_empty()
        && scheme
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'+' || b == b'-' || b == b'.');
    if valid && scheme != "https" && scheme != "http" {
        Some(scheme)
    } else {
        None
    }
}

fn parse_url_parts(raw: &str) -> Option<ParsedUrl> {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.bytes().any(|b| b.is_ascii_control()) {
        return None;
    }
    let scheme_end = trimmed.find("://")?;
    let scheme = trimmed[..scheme_end].to_ascii_lowercase();
    if scheme.is_empty()
        || !scheme
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'+' || b == b'-' || b == b'.')
    {
        return None;
    }

    let after_scheme = &trimmed[scheme_end + 3..];
    let authority_end = after_scheme
        .find(['/', '?', '#'])
        .unwrap_or(after_scheme.len());
    let authority = &after_scheme[..authority_end];
    if authority.is_empty() {
        return None;
    }

    let remainder = &after_scheme[authority_end..];
    let path_end = remainder.find(['?', '#']).unwrap_or(remainder.len());
    let raw_path = &remainder[..path_end];
    let path = if raw_path.is_empty() {
        "/".to_string()
    } else {
        raw_path.to_string()
    };

    let (has_userinfo, host_port) = if let Some(at_idx) = authority.rfind('@') {
        (true, &authority[at_idx + 1..])
    } else {
        (false, authority)
    };
    if host_port.is_empty() {
        return None;
    }

    let default_port = if scheme == "https" { 443 } else { 80 };
    let (host, effective_port) = if host_port.starts_with('[') {
        let close = host_port.find(']')?;
        let host_slice = &host_port[..=close];
        let after_bracket = &host_port[close + 1..];
        let port = if after_bracket.is_empty() {
            default_port
        } else {
            let port_str = after_bracket.strip_prefix(':')?;
            port_str.parse::<u16>().ok()?
        };
        (host_slice.to_string(), port)
    } else if let Some(colon) = host_port.rfind(':') {
        let port_str = &host_port[colon + 1..];
        let port = port_str.parse::<u16>().ok()?;
        (host_port[..colon].to_string(), port)
    } else {
        (host_port.to_string(), default_port)
    };

    if host.is_empty() {
        return None;
    }

    Some(ParsedUrl {
        scheme,
        host,
        effective_port,
        path,
        has_userinfo,
    })
}

fn resolve_redirect_location(orig: &ParsedUrl, location_raw: &str) -> Option<String> {
    let loc = location_raw.trim();
    if loc.is_empty() {
        return None;
    }
    if loc.contains("://") {
        return Some(loc.to_string());
    }
    let default_port = if orig.scheme == "https" { 443 } else { 80 };
    let authority = if orig.effective_port == default_port {
        orig.host.clone()
    } else {
        format!("{}:{}", orig.host, orig.effective_port)
    };

    if let Some(rest) = loc.strip_prefix("//") {
        return Some(format!("{}://{rest}", orig.scheme));
    }
    if loc.starts_with('/') {
        return Some(format!("{}://{authority}{loc}", orig.scheme));
    }
    if loc.starts_with('?') || loc.starts_with('#') {
        return Some(format!("{}://{authority}{}{loc}", orig.scheme, orig.path));
    }
    let dir = match orig.path.rfind('/') {
        Some(idx) => &orig.path[..=idx],
        None => "/",
    };
    Some(format!("{}://{authority}{dir}{loc}", orig.scheme))
}

// ---------------------------------------------------------------------
// Minimal zero-dependency JSON parser for manifest.json validation
// ---------------------------------------------------------------------

#[derive(Debug, Clone)]
enum JsonValue {
    Null,
    Bool,
    Number,
    String(String),
    Array(Vec<JsonValue>),
    Object(Vec<(String, JsonValue)>),
}

fn find_field<'a>(entries: &'a [(String, JsonValue)], key: &str) -> Option<&'a JsonValue> {
    entries.iter().rev().find(|(k, _)| k == key).map(|(_, v)| v)
}

fn find_required_non_empty_string(
    entries: &[(String, JsonValue)],
    key: &str,
) -> Result<String, String> {
    match find_field(entries, key) {
        Some(JsonValue::String(s)) if !s.trim().is_empty() => Ok(s.trim().to_string()),
        _ => Err(format!("manifest missing non-empty string field '{key}'")),
    }
}

fn find_optional_string(
    entries: &[(String, JsonValue)],
    key: &str,
) -> Result<Option<String>, String> {
    match find_field(entries, key) {
        None | Some(JsonValue::Null) => Ok(None),
        Some(JsonValue::String(s)) => {
            let trimmed = s.trim();
            if trimmed.is_empty() {
                Ok(None)
            } else {
                Ok(Some(trimmed.to_string()))
            }
        }
        Some(_) => Err(format!("manifest field '{key}' must be a string")),
    }
}

fn parse_resources(entries: &[(String, JsonValue)]) -> Result<WebModuleResourcesParsed, String> {
    match find_field(entries, "resources") {
        None | Some(JsonValue::Null) => Ok(WebModuleResourcesParsed {
            search: None,
            stream: None,
            lyrics: None,
            metadata: None,
        }),
        Some(JsonValue::Object(res_obj)) => Ok(WebModuleResourcesParsed {
            search: find_optional_string(res_obj, "search")?,
            stream: find_optional_string(res_obj, "stream")?,
            lyrics: find_optional_string(res_obj, "lyrics")?,
            metadata: find_optional_string(res_obj, "metadata")?,
        }),
        Some(_) => Err("manifest 'resources' field must be an object".to_string()),
    }
}

struct JsonParser<'a> {
    bytes: &'a [u8],
    pos: usize,
}

fn parse_json(input: &str) -> Result<JsonValue, String> {
    let mut parser = JsonParser {
        bytes: input.as_bytes(),
        pos: 0,
    };
    parser.skip_ws();
    let val = parser.parse_value(0)?;
    parser.skip_ws();
    if parser.pos != parser.bytes.len() {
        return Err("unexpected trailing characters in JSON".to_string());
    }
    Ok(val)
}

impl<'a> JsonParser<'a> {
    fn skip_ws(&mut self) {
        while self.pos < self.bytes.len() && self.bytes[self.pos].is_ascii_whitespace() {
            self.pos += 1;
        }
    }

    fn peek(&self) -> Option<u8> {
        self.bytes.get(self.pos).copied()
    }

    fn parse_value(&mut self, depth: usize) -> Result<JsonValue, String> {
        if depth > 64 {
            return Err("manifest JSON nesting depth exceeded".to_string());
        }
        self.skip_ws();
        match self.peek() {
            Some(b'{') => self.parse_object(depth + 1),
            Some(b'[') => self.parse_array(depth + 1),
            Some(b'"') => self.parse_string().map(JsonValue::String),
            Some(b't') => self.expect_literal(b"true", JsonValue::Bool),
            Some(b'f') => self.expect_literal(b"false", JsonValue::Bool),
            Some(b'n') => self.expect_literal(b"null", JsonValue::Null),
            Some(b'-') | Some(b'0'..=b'9') => self.parse_number(),
            _ => Err("unexpected token in manifest JSON".to_string()),
        }
    }

    fn expect_literal(&mut self, lit: &[u8], value: JsonValue) -> Result<JsonValue, String> {
        if self.bytes[self.pos..].starts_with(lit) {
            self.pos += lit.len();
            Ok(value)
        } else {
            Err("invalid JSON literal".to_string())
        }
    }

    fn parse_number(&mut self) -> Result<JsonValue, String> {
        let start = self.pos;
        if self.peek() == Some(b'-') {
            self.pos += 1;
        }
        while let Some(b) = self.peek() {
            if b.is_ascii_digit() || matches!(b, b'.' | b'e' | b'E' | b'+' | b'-') {
                self.pos += 1;
            } else {
                break;
            }
        }
        if self.pos == start {
            return Err("invalid JSON number".to_string());
        }
        Ok(JsonValue::Number)
    }

    fn parse_array(&mut self, depth: usize) -> Result<JsonValue, String> {
        self.pos += 1; // '['
        let mut items = Vec::new();
        self.skip_ws();
        if self.peek() == Some(b']') {
            self.pos += 1;
            return Ok(JsonValue::Array(items));
        }
        loop {
            items.push(self.parse_value(depth)?);
            self.skip_ws();
            match self.peek() {
                Some(b',') => self.pos += 1,
                Some(b']') => {
                    self.pos += 1;
                    return Ok(JsonValue::Array(items));
                }
                _ => return Err("expected ',' or ']' in JSON array".to_string()),
            }
        }
    }

    fn parse_object(&mut self, depth: usize) -> Result<JsonValue, String> {
        self.pos += 1; // '{'
        let mut entries = Vec::new();
        self.skip_ws();
        if self.peek() == Some(b'}') {
            self.pos += 1;
            return Ok(JsonValue::Object(entries));
        }
        loop {
            self.skip_ws();
            let key = self.parse_string()?;
            self.skip_ws();
            if self.peek() != Some(b':') {
                return Err("expected ':' after JSON object key".to_string());
            }
            self.pos += 1;
            let val = self.parse_value(depth)?;
            entries.push((key, val));
            self.skip_ws();
            match self.peek() {
                Some(b',') => self.pos += 1,
                Some(b'}') => {
                    self.pos += 1;
                    return Ok(JsonValue::Object(entries));
                }
                _ => return Err("expected ',' or '}' in JSON object".to_string()),
            }
        }
    }

    fn parse_string(&mut self) -> Result<String, String> {
        if self.peek() != Some(b'"') {
            return Err("expected string literal".to_string());
        }
        self.pos += 1;
        let mut out = String::new();
        while self.pos < self.bytes.len() {
            let b = self.bytes[self.pos];
            if b == b'"' {
                self.pos += 1;
                return Ok(out);
            }
            if b == b'\\' {
                self.pos += 1;
                let esc = self
                    .bytes
                    .get(self.pos)
                    .copied()
                    .ok_or_else(|| "unterminated escape sequence".to_string())?;
                self.pos += 1;
                match esc {
                    b'"' => out.push('"'),
                    b'\\' => out.push('\\'),
                    b'/' => out.push('/'),
                    b'b' => out.push('\u{0008}'),
                    b'f' => out.push('\u{000C}'),
                    b'n' => out.push('\n'),
                    b'r' => out.push('\r'),
                    b't' => out.push('\t'),
                    b'u' => {
                        if self.pos + 4 > self.bytes.len() {
                            return Err("incomplete \\u escape".to_string());
                        }
                        let hex = std::str::from_utf8(&self.bytes[self.pos..self.pos + 4])
                            .map_err(|_| "invalid UTF-8 in \\u escape".to_string())?;
                        let code = u32::from_str_radix(hex, 16)
                            .map_err(|_| "invalid hex in \\u escape".to_string())?;
                        self.pos += 4;
                        if let Some(ch) = char::from_u32(code) {
                            out.push(ch);
                        }
                    }
                    _ => return Err("unsupported JSON escape sequence".to_string()),
                }
            } else if b < 0x80 {
                out.push(b as char);
                self.pos += 1;
            } else {
                let s = std::str::from_utf8(&self.bytes[self.pos..])
                    .map_err(|_| "invalid UTF-8 string in manifest".to_string())?;
                let ch = s
                    .chars()
                    .next()
                    .ok_or_else(|| "unexpected EOF in string".to_string())?;
                out.push(ch);
                self.pos += ch.len_utf8();
            }
        }
        Err("unterminated JSON string".to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn declared_policy() -> ModuleSandboxPolicy {
        ModuleSandboxPolicy {
            origin_host: "mod.example.com".to_string(),
            has_declared_domains: true,
            declared_domains: vec![
                "cdn.example.com".to_string(),
                "art.example.com".to_string(),
                "example.com".to_string(),
            ],
            user_approved_hosts: vec!["sub.example.com".to_string()],
            allow_local_http: false,
        }
    }

    #[test]
    fn declared_domain_validation_rejects_wildcards_ports_paths_schemes_uppercase_and_ips() {
        assert_eq!(
            validate_declared_domain("cdn.example.com"),
            Ok("cdn.example.com".to_string())
        );
        assert!(validate_declared_domain("*.example.com").is_err());
        assert!(validate_declared_domain("cdn.example.com:8443").is_err());
        assert!(validate_declared_domain("cdn.example.com/api").is_err());
        assert!(validate_declared_domain("https://cdn.example.com").is_err());
        assert!(validate_declared_domain("CDN.example.com").is_err());
        assert!(validate_declared_domain("127.0.0.1").is_err());
        assert!(validate_declared_domain("[::1]").is_err());
    }

    #[test]
    fn exact_host_matching_rejects_unlisted_subdomains() {
        let policy = declared_policy();
        let origin_ok =
            evaluate_module_url(&policy, "https://mod.example.com/v1/search", &[], false);
        assert!(origin_ok.allowed);

        let cdn_ok = evaluate_module_url(&policy, "https://cdn.example.com/seg.m4s", &[], false);
        assert!(cdn_ok.allowed);

        // User-approved fallback is ignored when manifest declares domains;
        // allowing `example.com` does NOT permit `sub.example.com`.
        let sub_blocked = evaluate_module_url(&policy, "https://sub.example.com/track", &[], false);
        assert!(!sub_blocked.allowed);
        assert_eq!(sub_blocked.block_code, ModuleBlockCode::HostNotAllowlisted);
    }

    #[test]
    fn ssrf_blocks_private_loopback_link_local_and_ipv6_ranges() {
        let policy = ModuleSandboxPolicy {
            origin_host: "mod.example.com".to_string(),
            has_declared_domains: false,
            declared_domains: Vec::new(),
            user_approved_hosts: vec![
                "127.0.0.1".to_string(),
                "10.0.0.1".to_string(),
                "172.16.0.5".to_string(),
                "192.168.1.50".to_string(),
                "169.254.169.254".to_string(),
                "::1".to_string(),
                "fd00::1".to_string(),
                "localhost".to_string(),
            ],
            allow_local_http: false,
        };

        for url in [
            "http://127.0.0.1:8080/a",
            "https://10.0.0.1/a",
            "https://172.16.0.5/a",
            "https://192.168.1.50/a",
            "https://169.254.169.254/latest",
            "https://[::1]/a",
            "https://[fd00::1]/a",
            "https://localhost/a",
            "https://[::ffff:127.0.0.1]/a",
        ] {
            let dec = evaluate_module_url(&policy, url, &[], false);
            assert!(!dec.allowed, "expected SSRF block for {url}");
            assert_eq!(dec.block_code, ModuleBlockCode::SsrfBlocked);
        }

        // Local server toggle permits HTTP & private/loopback when explicitly enabled.
        let mut local_ok_policy = policy.clone();
        local_ok_policy.allow_local_http = true;
        let dec = evaluate_module_url(
            &local_ok_policy,
            "http://192.168.1.50:8080/track",
            &[],
            false,
        );
        assert!(dec.allowed);
        // Public hosts still require HTTPS even when local HTTP toggle is enabled.
        let public_http =
            evaluate_module_url(&local_ok_policy, "http://mod.example.com/track", &[], false);
        assert!(!public_http.allowed);
        assert_eq!(public_http.block_code, ModuleBlockCode::HttpsRequired);
    }

    #[test]
    fn redirect_blocks_https_downgrade_and_strips_cross_origin_headers_and_body() {
        let policy = declared_policy();
        let downgrade = evaluate_redirect(&ModuleRedirectRequest {
            policy: policy.clone(),
            original_url: "https://mod.example.com/stream".to_string(),
            status_code: 302,
            location_header: "http://cdn.example.com/stream".to_string(),
            original_method: "GET".to_string(),
            has_request_body: false,
            header_names: vec!["Authorization".to_string(), "Range".to_string()],
            resolved_target_ips: Vec::new(),
        });
        assert!(!downgrade.allowed);
        assert_eq!(downgrade.block_code, ModuleBlockCode::HttpsDowngrade);

        let cross_get = evaluate_redirect(&ModuleRedirectRequest {
            policy: policy.clone(),
            original_url: "https://mod.example.com/track".to_string(),
            status_code: 302,
            location_header: "https://cdn.example.com/audio.flac".to_string(),
            original_method: "GET".to_string(),
            has_request_body: false,
            header_names: vec![
                "Authorization".to_string(),
                "Cookie".to_string(),
                "X-Custom-Token".to_string(),
                "Accept".to_string(),
                "User-Agent".to_string(),
                "Range".to_string(),
            ],
            resolved_target_ips: Vec::new(),
        });
        assert!(cross_get.allowed);
        assert!(cross_get.cross_origin);
        assert_eq!(
            cross_get.retained_headers,
            vec!["Accept", "User-Agent", "Range"]
        );

        let cross_post_307 = evaluate_redirect(&ModuleRedirectRequest {
            policy: policy.clone(),
            original_url: "https://mod.example.com/search".to_string(),
            status_code: 307,
            location_header: "https://cdn.example.com/search".to_string(),
            original_method: "POST".to_string(),
            has_request_body: true,
            header_names: vec!["Accept".to_string()],
            resolved_target_ips: Vec::new(),
        });
        assert!(!cross_post_307.allowed);
        assert_eq!(
            cross_post_307.block_code,
            ModuleBlockCode::CrossOriginBodyRefused
        );

        let cross_post_303 = evaluate_redirect(&ModuleRedirectRequest {
            policy,
            original_url: "https://mod.example.com/search".to_string(),
            status_code: 303,
            location_header: "https://cdn.example.com/result".to_string(),
            original_method: "POST".to_string(),
            has_request_body: true,
            header_names: vec!["Authorization".to_string(), "Accept".to_string()],
            resolved_target_ips: Vec::new(),
        });
        assert!(cross_post_303.allowed);
        assert_eq!(cross_post_303.next_method, "GET");
        assert!(cross_post_303.drop_request_body);
        assert_eq!(cross_post_303.retained_headers, vec!["Accept"]);
    }

    #[test]
    fn manifest_parser_handles_declared_and_undeclared_domains() {
        let json = r#"{
            "id": "acme-audio",
            "name": "Acme Audio",
            "version": "2.1.0",
            "domains": ["cdn.acme.org", "art.acme.org"],
            "resources": {
                "search": "/api/search",
                "stream": "/api/stream",
                "lyrics": "/api/lyrics",
                "metadata": "/api/meta"
            }
        }"#;
        let parsed =
            parse_and_validate_manifest(json, "https://mod.acme.org/manifest.json").unwrap();
        assert_eq!(parsed.id, "acme-audio");
        assert_eq!(parsed.origin_host, "mod.acme.org");
        assert!(parsed.has_declared_domains);
        assert_eq!(parsed.domains, vec!["cdn.acme.org", "art.acme.org"]);
        assert_eq!(parsed.resources.search.as_deref(), Some("/api/search"));

        let legacy_json = r#"{"id":"legacy","name":"Legacy Mod","version":"1.0"}"#;
        let legacy =
            parse_and_validate_manifest(legacy_json, "https://legacy.org/manifest.json").unwrap();
        assert!(!legacy.has_declared_domains);
        assert!(legacy.domains.is_empty());
    }

    #[test]
    fn sandbox_blocks_local_file_and_content_schemes_strips_tokens_and_enforces_size_limit() {
        let policy = declared_policy();
        for local_url in [
            "file:///etc/passwd",
            "file:///data/data/com.aistudio.dazzit.kxmpzq/shared_prefs/spotify.xml",
            "content://media/external/audio/media/1",
        ] {
            let dec = evaluate_module_url(&policy, local_url, &[], false);
            assert!(!dec.allowed, "local URL must be blocked: {local_url}");
            assert_eq!(dec.block_code, ModuleBlockCode::UnsupportedScheme);
        }

        let headers = vec![
            "Authorization".to_string(),
            "Cookie".to_string(),
            "client-token".to_string(),
            "X-Auth-Token".to_string(),
            "Accept".to_string(),
            "Range".to_string(),
        ];
        let safe = strip_sensitive_module_headers(&headers);
        assert_eq!(safe, vec!["Accept", "Range"]);

        let huge_manifest = format!(
            "{{\"id\":\"big\",\"name\":\"{}\"}}",
            "a".repeat(MAX_MANIFEST_BYTES + 64)
        );
        assert!(
            parse_and_validate_manifest(&huge_manifest, "https://mod.acme.org/m.json").is_err()
        );
        assert_eq!(MAX_MODULE_PAYLOAD_BYTES, 8 * 1024 * 1024);
        assert_eq!(MAX_MODULE_TIMEOUT_MS, 12_000);
    }
}
