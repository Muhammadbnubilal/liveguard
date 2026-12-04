package com.liveguard.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import okhttp3.*
import org.json.JSONObject
import org.webrtc.*
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {
    private val client = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build()
    private var socket: WebSocket? = null
    private var factory: PeerConnectionFactory? = null
    private var peer: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localTrack: AudioTrack? = null
    private var role = ""
    private var roomCode = ""
    private var pendingOffer: SessionDescription? = null

    private lateinit var status: TextView
    private lateinit var codeInput: EditText
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var serverInput: EditText
    private lateinit var senderButton: Button
    private lateinit var receiverButton: Button

    // Change this to your deployed WSS signaling server URL.
    private val defaultServer = "wss://YOUR-SERVER-HOST"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        initializeWebRtc()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 36, 28, 28)
            setBackgroundColor(android.graphics.Color.rgb(16, 29, 43))
        }
        fun label(text: String, size: Float = 16f) = TextView(this).apply {
            this.text = text; textSize = size
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 12)
        }
        fun button(text: String) = Button(this).apply { this.text = text }
        root.addView(label("◈  LIVEGUARD", 24f))
        root.addView(label("Live audio security connection", 14f))
        status = label("Not connected", 15f)
        root.addView(status)
        serverInput = EditText(this).apply {
            setSingleLine(); setText(defaultServer); hint = "Secure WSS server URL"
            setTextColor(-1); setHintTextColor(0xFFB8C7D5.toInt())
        }
        root.addView(serverInput)
        senderButton = button("Set up this phone as SENDER")
        receiverButton = button("Connect as RECEIVER")
        root.addView(senderButton); root.addView(receiverButton)
        codeInput = EditText(this).apply {
            setSingleLine(); hint = "Enter pairing code"
            setTextColor(-1); setHintTextColor(0xFFB8C7D5.toInt())
        }
        root.addView(codeInput)
        startButton = button("START LIVE AUDIO")
        stopButton = button("STOP / DISCONNECT")
        root.addView(startButton); root.addView(stopButton)
        root.addView(label("Audio starts only after the sender presses Start.\nKeep this app open during the session.", 12f))
        setContentView(ScrollView(this).apply { addView(root) })

        senderButton.setOnClickListener { beginSenderSetup() }
        receiverButton.setOnClickListener { beginReceiverSetup() }
        startButton.setOnClickListener { startAudio() }
        stopButton.setOnClickListener { stopSession() }
    }

    private fun initializeWebRtc() {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions()
        )
        factory = PeerConnectionFactory.builder().createPeerConnectionFactory()
    }

    private fun connectSocket(onReady: () -> Unit) {
        val url = serverInput.text.toString().trim()
        if (!url.startsWith("wss://")) {
            status.text = "Use a deployed secure wss:// server address."
            return
        }
        status.text = "Connecting securely to signaling server…"
        socket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                runOnUiThread { onReady() }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                runOnUiThread { handleSignal(JSONObject(text)) }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                runOnUiThread { status.text = "Connection error: ${t.localizedMessage}" }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                runOnUiThread { status.text = "Disconnected" }
            }
        })
    }

    private fun beginSenderSetup() {
        role = "sender"
        connectSocket {
            socket?.send(JSONObject().put("type", "create").toString())
            status.text = "Requesting a private pairing code…"
        }
    }

    private fun beginReceiverSetup() {
        role = "receiver"
        val code = codeInput.text.toString().trim().uppercase()
        if (code.length < 6) { status.text = "Enter the pairing code from the sender."; return }
        roomCode = code
        connectSocket {
            socket?.send(JSONObject().put("type", "join").put("code", roomCode).toString())
            status.text = "Joining session…"
        }
    }

    private fun handleSignal(msg: JSONObject) {
        when (msg.optString("type")) {
            "created" -> {
                roomCode = msg.optString("code")
                status.text = "Pairing code: $roomCode\nShare it with your receiver."
                codeInput.setText(roomCode)
            }
            "joined" -> status.text = "Paired. Sender must press Start."
            "peer-joined" -> status.text = "Receiver connected. Press Start when ready."
            "offer" -> {
                val sdp = SessionDescription(SessionDescription.Type.OFFER, msg.getString("sdp"))
                pendingOffer = sdp
                createPeer(false)
                peer?.setRemoteDescription(object : SdpObserverAdapter() {
                    override fun onSetSuccess() { createAnswer() }
                }, sdp)
            }
            "answer" -> {
                val sdp = SessionDescription(SessionDescription.Type.ANSWER, msg.getString("sdp"))
                peer?.setRemoteDescription(SdpObserverAdapter(), sdp)
            }
            "ice" -> {
                val candidate = IceCandidate(
                    msg.optString("mid").ifBlank { "0" },
                    msg.optInt("mline", 0),
                    msg.getString("candidate")
                )
                peer?.addIceCandidate(candidate)
            }
            "error" -> status.text = msg.optString("message", "Signaling error")
            "peer-left" -> status.text = "Other phone disconnected."
        }
    }

    private fun startAudio() {
        if (role != "sender") { status.text = "Only the sender can start microphone streaming."; return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 41)
            return
        }
        if (roomCode.isBlank() || socket == null) { status.text = "Set up sender and wait for receiver first."; return }
        createPeer(true)
        val constraints = MediaConstraints()
        audioSource = factory?.createAudioSource(constraints)
        localTrack = factory?.createAudioTrack("liveguard-audio", audioSource)
        localTrack?.setEnabled(true)
        peer?.addTrack(localTrack, listOf("liveguard-stream"))
        peer?.createOffer(object : SdpObserverAdapter() {
            override fun onCreateSuccess(desc: SessionDescription) {
                peer?.setLocalDescription(SdpObserverAdapter(), desc)
                socket?.send(JSONObject().put("type", "offer").put("sdp", desc.description).toString())
                status.text = "LIVE AUDIO ACTIVE — microphone streaming"
            }
        }, MediaConstraints())
    }

    private fun createPeer(addLocalAudio: Boolean) {
        if (peer != null) return
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        peer = factory?.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onIceCandidate(c: IceCandidate) {
                socket?.send(JSONObject().put("type", "ice").put("candidate", c.sdp)
                    .put("mid", c.sdpMid).put("mline", c.sdpMLineIndex).toString())
            }
            override fun onTrack(transceiver: RtpTransceiver) {
                runOnUiThread { status.text = "CONNECTED — receiving live audio" }
            }
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                runOnUiThread { status.text = "Audio connection: $state" }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
            override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
            override fun onDataChannel(channel: DataChannel) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<MediaStream>) {}
        })
    }

    private fun createAnswer() {
        peer?.createAnswer(object : SdpObserverAdapter() {
            override fun onCreateSuccess(desc: SessionDescription) {
                peer?.setLocalDescription(SdpObserverAdapter(), desc)
                socket?.send(JSONObject().put("type", "answer").put("sdp", desc.description).toString())
                status.text = "Answer sent. Connecting to sender…"
            }
        }, MediaConstraints())
    }

    private fun stopSession() {
        localTrack?.setEnabled(false)
        localTrack?.dispose(); localTrack = null
        audioSource?.dispose(); audioSource = null
        peer?.close(); peer?.dispose(); peer = null
        socket?.close(1000, "User stopped session"); socket = null
        roomCode = ""
        status.text = "Session stopped. Microphone is not streaming."
    }

    override fun onDestroy() {
        stopSession()
        factory?.dispose()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            status.text = "Microphone permission granted. Press Start Live Audio."
        } else if (requestCode == 41) status.text = "Microphone permission denied."
    }
}

open class SdpObserverAdapter : SdpObserver {
    override fun onCreateSuccess(desc: SessionDescription) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String) {}
    override fun onSetFailure(error: String) {}
}
