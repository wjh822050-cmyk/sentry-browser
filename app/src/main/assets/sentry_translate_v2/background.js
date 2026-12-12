const NATIVE_APP = "sentry-browser";
const NATIVE_HANDSHAKE_TIMEOUT_MS = 5000;
let nativePort = null;
let reconnectTimer = null;
let handshakeTimer = null;
let connecting = false;
let nativeReady = false;
const contentPorts = new Set();

function broadcastToContent(payload) {
  for (const port of [...contentPorts]) {
    try { port.postMessage({ type: "fromNative", payload }); }
    catch (_) { contentPorts.delete(port); }
  }
}

function clearHandshakeTimer() {
  if (handshakeTimer !== null) {
    clearTimeout(handshakeTimer);
    handshakeTimer = null;
  }
}

function scheduleReconnect() {
  if (reconnectTimer !== null) return;
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null;
    connectNative();
  }, 1500);
}

function connectNative() {
  if (nativePort || connecting) return;
  connecting = true;
  try {
    const port = browser.runtime.connectNative(NATIVE_APP);
    nativePort = port;
    connecting = false;
    nativeReady = false;

    port.onMessage.addListener(message => {
      if (message && message.type === "nativeReady") {
        nativeReady = true;
        clearHandshakeTimer();
      }
      broadcastToContent(message);
    });

    port.onDisconnect.addListener(() => {
      clearHandshakeTimer();
      if (nativePort === port) nativePort = null;
      connecting = false;
      nativeReady = false;
      broadcastToContent({ type: "bridgeDisconnected" });
      scheduleReconnect();
    });

    // GeckoView may create the extension port before Android has registered
    // its MessageDelegate. Never keep that half-open port indefinitely.
    handshakeTimer = setTimeout(() => {
      handshakeTimer = null;
      if (nativePort !== port || nativeReady) return;
      broadcastToContent({ type: "bridgeHandshakeTimeout" });
      try { port.disconnect(); } catch (_) {
        if (nativePort === port) nativePort = null;
        connecting = false;
        scheduleReconnect();
      }
    }, NATIVE_HANDSHAKE_TIMEOUT_MS);

    port.postMessage({ type: "backgroundReady" });
  } catch (error) {
    connecting = false;
    nativePort = null;
    nativeReady = false;
    clearHandshakeTimer();
    broadcastToContent({ type: "bridgeConnectError", error: String(error) });
    scheduleReconnect();
  }
}

browser.runtime.onConnect.addListener(port => {
  if (port.name !== "sentry-page-translation") return;
  contentPorts.add(port);
  port.onMessage.addListener(message => {
    if (!nativePort || !nativeReady || !message) return;
    try { nativePort.postMessage(message); } catch (_) {
      clearHandshakeTimer();
      nativePort = null;
      nativeReady = false;
      scheduleReconnect();
    }
  });
  port.onDisconnect.addListener(() => contentPorts.delete(port));
  if (nativeReady) {
    try { port.postMessage({ type: "fromNative", payload: { type: "nativeReady" } }); } catch (_) {}
  }
});

connectNative();
