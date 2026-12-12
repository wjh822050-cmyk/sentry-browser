const NATIVE_APP = "sentry-browser";
let nativePort = null;
let reconnectTimer = null;
let connecting = false;
let nativeReady = false;
const contentPorts = new Set();

function broadcastToContent(payload) {
  for (const port of [...contentPorts]) {
    try { port.postMessage({ type: "fromNative", payload }); }
    catch (_) { contentPorts.delete(port); }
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

    port.onMessage.addListener(message => {
      if (message && message.type === "nativeReady") nativeReady = true;
      broadcastToContent(message);
    });

    port.onDisconnect.addListener(() => {
      nativePort = null;
      connecting = false;
      nativeReady = false;
      broadcastToContent({ type: "bridgeDisconnected" });
      scheduleReconnect();
    });

    port.postMessage({ type: "backgroundReady" });
  } catch (error) {
    connecting = false;
    broadcastToContent({ type: "bridgeConnectError", error: String(error) });
    scheduleReconnect();
  }
}

browser.runtime.onConnect.addListener(port => {
  if (port.name !== "sentry-page-translation") return;
  contentPorts.add(port);
  port.onMessage.addListener(message => {
    if (!nativePort || !message) return;
    try { nativePort.postMessage(message); } catch (_) {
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
