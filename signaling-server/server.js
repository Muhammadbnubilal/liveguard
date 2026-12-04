const WebSocket = require("ws");
const crypto = require("crypto");
const server = new WebSocket.Server({ port: process.env.PORT || 8080 });
const rooms = new Map();

function send(ws, data) {
  if (ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify(data));
}
function code() {
  return crypto.randomBytes(5).toString("hex").toUpperCase();
}
server.on("connection", ws => {
  ws.on("message", raw => {
    let m;
    try { m = JSON.parse(raw.toString()); } catch { return send(ws, {type:"error", message:"Invalid message"}); }

    if (m.type === "create") {
      let id;
      do { id = code(); } while (rooms.has(id));
      rooms.set(id, { sender: ws, receiver: null });
      ws.room = id; ws.role = "sender";
      return send(ws, { type: "created", code: id });
    }

    if (m.type === "join") {
      const id = String(m.code || "").toUpperCase();
      const room = rooms.get(id);
      if (!room || !room.sender || room.receiver) return send(ws, {type:"error", message:"Pairing code invalid or session unavailable"});
      room.receiver = ws; ws.room = id; ws.role = "receiver";
      send(ws, {type:"joined"});
      send(room.sender, {type:"peer-joined"});
      return;
    }

    if (["offer", "answer", "ice"].includes(m.type)) {
      const room = rooms.get(ws.room);
      if (!room) return send(ws, {type:"error", message:"Session no longer exists"});
      const other = ws.role === "sender" ? room.receiver : room.sender;
      if (!other) return send(ws, {type:"error", message:"Other phone is not connected"});
      const allowed = { type: m.type };
      if (m.type === "ice") {
        allowed.candidate = String(m.candidate || "");
        allowed.mid = String(m.mid || "0");
        allowed.mline = Number(m.mline || 0);
      } else allowed.sdp = String(m.sdp || "");
      return send(other, allowed);
    }
  });

  ws.on("close", () => {
    const room = rooms.get(ws.room);
    if (!room) return;
    const other = ws.role === "sender" ? room.receiver : room.sender;
    if (other) send(other, {type:"peer-left"});
    rooms.delete(ws.room);
  });
});
console.log("LiveGuard signaling server listening on", process.env.PORT || 8080);
