# BYOS v1 · Bring Your Own Source

An add-on is a UTF-8 catalog. No scripts, plugins, credentials, binaries or provider-specific client code are run. Supply a source you are authorized to use. The player ships with no catalog.

## Publishing a source

Copy [dazzit-source.json](dazzit-source.json) to the root of a public GitHub repository. Replace the placeholder fields with your own metadata and absolute HTTPS audio URLs. Each item needs a title and url. Artist and album are optional. Use a public host serving FLAC, PCM WAV or ALAC in M4A with HTTP byte ranges and stable content. Do not put passwords, keys or private tokens in links.

Paste a GitHub repository link, a GitHub file or folder URL, a raw URL or another HTTPS link to a readable catalog. A repository resolves to HEAD/dazzit-source.json. Pin a GitHub file URL to a commit for immutable data. Static UTF-8 M3U and M3U8 with absolute links are also accepted. #PLAYLIST and #EXTINF are optional. HLS, relative paths and live radio are unsupported.

## Android integration

See [the UI contract](GEMINI-UI.md). Preview is explicit. Display the origin, source name, count and media hostnames before install. Re-run preview for refresh and confirm before replacing a source. A failed refresh leaves prior data intact. Installation stores URLs and metadata in app-private preferences. Removal prevents future opens. Stop any active playback separately.

## Limits

Catalogs up to 1 MiB and 2,000 entries. Public HTTPS DNS names on port 443 only. Each redirect is checked. Two 512 KiB audio windows are cached per descriptor. The stream needs correct 206 responses and Content-Range. Changed lengths or changed validators fail closed. Seeking reopens the remote file. Network stalls can still cause underruns. No claim of verified bit-perfect network output.

This is a backend contract for Gemini. An arbitrary project's source tree or an instance list does not supply a catalog. Authentication, dynamic search adapters, provider-specific APIs and larger-scale buffering belong to a future provider phase.
