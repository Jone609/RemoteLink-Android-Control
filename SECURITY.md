# Rivo Security and Network Boundary

## Current development-branch status

This branch is a development build, not a production-ready public remote-access service.

- The Android control server currently listens on TCP port 8080 through NanoHTTPD.
- The current web control page and signaling API are still served over plain HTTP.
- Pairing codes are sent in the `X-Rivo-Pairing-Code` request header rather than URL query strings.
- Authentication failures are rate-limited per remote IP (five failures in a 60-second window cause a 60-second temporary block).
- POST bodies are capped at 64 KiB; ICE candidate count and candidate field sizes are bounded.
- The Android manifest no longer grants the app general cleartext *outbound* traffic permission. This does not encrypt inbound HTTP served by NanoHTTPD.
- The accessibility service does not request window-content retrieval. Its event subscription has been narrowed from all event types.

## Firewall and safe-use guidance for this build

Until the relay architecture and TLS deployment are complete:

1. Use only on a trusted private network.
2. Do not create router port-forwarding rules for TCP 8080.
3. Do not expose the Android device's HTTP server directly to the public internet.
4. Stop the Rivo remote service when it is not in use.
5. Treat the six-digit pairing code as a temporary local-network secret. The current HTTP transport does not protect it from an attacker who can observe the same network.
6. A phone and tablet on different networks are not yet supported reliably by this build.

The app-level checks are not a replacement for Android OS firewall controls, router firewall policy, or encrypted transport.

## Production cross-network architecture (not yet deployed)

The intended design is:

- Android device initiates an outbound authenticated TLS connection to a signaling/relay service. No inbound router port opening is required on the tablet.
- iPhone authenticates to the same service over HTTPS/WSS.
- WebRTC attempts ICE direct connectivity using STUN first.
- A managed TURN service provides relay fallback when NAT/firewall policy prevents direct connectivity. TURN credentials must be short-lived and issued by an authenticated backend; long-lived TURN secrets must never be embedded in the APK or web page.
- Video and control use separate WebRTC media/data channels. The control channel uses bounded queues, sequence numbers, timeouts, and explicit pointer-release/cancel handling.
- Device enrollment uses high-entropy device credentials, revocable sessions, short-lived access tokens, and auditable pairing approval.
- Production endpoints require TLS, request-size limits, per-device and per-IP rate limits, replay protection, and abuse monitoring.

## Release gate

Do not label a build production-ready until all of the following are verified:

- HTTPS/WSS signaling with certificate validation.
- TURN relay tested from restrictive mobile and Wi-Fi networks.
- Cross-network tests in both directions (Wi-Fi to cellular and cellular to Wi-Fi).
- Unauthorized pairing, brute-force throttling, expired-token, replay, and disconnect-release tests.
- Automated build and unit tests, followed by real iPhone Safari and Android device tests.
