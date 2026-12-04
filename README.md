# LiveGuard — Android live audio starter

This is a **starter project**, not a production-ready security product. It contains:
- Native Android app source (Kotlin)
- WebRTC audio transport
- A small Node.js WebSocket signaling server
- Manual sender start, Android microphone permission, visible in-app status, and stop/disconnect

## Important limitations in this starter
- Keep the app open on both phones while testing. Background/locked-screen operation is not implemented.
- The included server keeps pairing rooms in memory; restarting it ends all sessions.
- The example uses a public STUN server only. Some mobile networks require a TURN relay server for WebRTC to connect.
- WebRTC media is encrypted in transit (DTLS-SRTP), but production deployment still needs authenticated pairing, rate limits, abuse controls, monitoring, and a properly secured TURN service.
- Do not use this to listen to anyone without their knowledge and consent. The sender must deliberately start the session and grant microphone permission.

## 1. Run the signaling server
Use a Node.js host that supports WebSockets:
```bash
cd signaling-server
npm install
npm start
```
For real phones over the internet, deploy it behind HTTPS and use a `wss://` URL. Do not expose the plain `ws://` endpoint to the public internet.

## 2. Configure Android
Open the `LiveGuard` folder in Android Studio. Let Gradle sync.
In `MainActivity.kt`, replace:
```kotlin
private val defaultServer = "wss://YOUR-SERVER-HOST"
```
with your deployed secure WebSocket URL, for example `wss://your-domain.example`.

Build > Build Bundle(s) / APK(s) > Build APK(s).

## 3. Pair two phones
1. Install the APK on both Android phones.
2. On Phone A, tap **Set up this phone as SENDER**. Share the displayed pairing code with the person holding Phone B.
3. On Phone B, enter the code and tap **Connect as RECEIVER**.
4. On Phone A, grant microphone permission and tap **START LIVE AUDIO**.
5. Tap **STOP / DISCONNECT** to end the session.

## Production work still required
Before relying on this for security, add:
- A TURN server and test on different carriers/Wi-Fi networks.
- A short-lived pairing token delivered out-of-band, device approval, and authenticated signaling.
- A foreground service with the required Android microphone service declarations and persistent notification, plus clear stop controls.
- Pending ICE candidate buffering, reconnect handling, and robust session state management.
- Server-side TLS, room expiration, connection limits, logging policy, and security review.
- Test audio routing, echo cancellation, and Android version/device compatibility.

## Project structure
```
LiveGuard/
  app/                  Android app source
  signaling-server/     WebSocket signaling backend
```


## Build an APK without installing Android Studio (Windows PC)
You can use GitHub Actions to build the APK in the cloud:
1. Create a GitHub account and a new repository.
2. Extract this ZIP on Windows.
3. Upload the **contents** of the extracted `LiveGuard` folder to the repository (including the hidden `.github` folder and its `workflows/android-build.yml` file). Do not upload only the ZIP.
4. Open the repository's **Actions** tab. Run **Build LiveGuard APK** using **Run workflow**, or push the files to the `main` branch.
5. When the workflow finishes successfully, open the run and download the `LiveGuard-debug-apk` artifact.
6. Extract the downloaded artifact ZIP to get `app-debug.apk`.

This only builds the starter APK. It does **not** deploy the signaling server or configure its URL. Before two phones can connect over the internet, deploy `signaling-server` to a WebSocket host with TLS, then replace the placeholder `wss://YOUR-SERVER-HOST` in `MainActivity.kt` and run the cloud build again.
