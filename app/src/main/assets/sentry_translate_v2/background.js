const NATIVE_APP = "sentry-browser";
let nativePort = null;
let reconnectTimer = null;
let connecting = false;
let pendingMessages = [];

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
      browser.runtime.sendMessage({ type: "fromNative", payload: message }).catch(() => {});
    });

    port.onDisconnect.addListener(() => {
      const error = browser.runtime.lastError;
      nativePort = null;
      connecting = false;
      browser.runtime.sendMessage({
        type: "fromNative",
        payload: { type: "bridgeDisconnected", error: error ? String(error.message || error) : "unknown" }
      }).catch(() => {});
      scheduleReconnect();
    });

    port.postMessage({ type: "backgroundReady" });
    for (const message of pendingMessages.splice(0)) {
      try { port.postMessage(message); } catch (_) { pendingMessages.unshift(message); break; }
    }
  } catch (error) {
    connecting = false;
    browser.runtime.sendMessage({
      type: "fromNative",
      payload: { type: "bridgeConnectError", error: String(error) }
    }).catch(() => {});
    scheduleReconnect();
  }
}

browser.runtime.onMessage.addListener(message => {
  if (!message || message.type !== "toNative" || !message.payload) return;
  if (nativePort) {
    try { nativePort.postMessage(message.payload); }
    catch (_) { pendingMessages.push(message.payload); }
  } else {
    pendingMessages.push(message.payload);
    connectNative();
  }
});

connectNative();
