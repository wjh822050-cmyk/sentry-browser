let nativePort = null;
let pageNodes = [];

function showNotice(message) {
  let notice = document.getElementById("__sentry_translation_notice");
  if (!notice) {
    notice = document.createElement("div");
    notice.id = "__sentry_translation_notice";
    notice.style.cssText = "position:fixed;z-index:2147483647;top:12px;left:50%;transform:translateX(-50%);max-width:90vw;padding:10px 14px;border-radius:12px;background:#203a5d;color:#fff;font:14px sans-serif;box-shadow:0 3px 14px rgba(0,0,0,.25);";
    (document.documentElement || document.body).appendChild(notice);
  }
  notice.textContent = message;
  clearTimeout(notice.__sentryTimer);
  notice.__sentryTimer = setTimeout(() => notice.remove(), 3200);
}

function collectPageText() {
  pageNodes = [];
  const texts = [];
  let total = 0;
  const ignored = "SCRIPT,STYLE,NOSCRIPT,TEXTAREA,INPUT,BUTTON,SELECT,OPTION,SVG,CANVAS,CODE,PRE";
  const walker = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT);
  let node;
  while ((node = walker.nextNode())) {
    const parent = node.parentElement;
    if (!parent || parent.closest(ignored) || parent.isContentEditable) continue;
    const raw = node.nodeValue || "";
    const value = raw.trim();
    if (value.length < 2 || value.length > 800) continue;
    if (pageNodes.length >= 100 || total + value.length > 10000) break;
    const leading = raw.match(/^\s*/)?.[0] || "";
    const trailing = raw.match(/\s*$/)?.[0] || "";
    pageNodes.push({ node, leading, trailing });
    texts.push(value);
    total += value.length;
  }
  return texts;
}

function connectNativePort() {
  if (nativePort) return;
  try {
    const port = browser.runtime.connectNative("sentry-browser");
    nativePort = port;
    port.onMessage.addListener((message) => {
      if (!message || typeof message !== "object") return;
      if (message.type === "translatePage") {
        const texts = collectPageText();
        if (!texts.length) {
          showNotice("当前网页没有找到可翻译的正文。");
          return;
        }
        port.postMessage({ type: "pageText", texts });
        showNotice("正在翻译网页内容…");
      } else if (message.type === "translated" && Array.isArray(message.translations)) {
        const count = Math.min(pageNodes.length, message.translations.length);
        for (let index = 0; index < count; index++) {
          const entry = pageNodes[index];
          if (entry && entry.node && entry.node.isConnected) {
            entry.node.nodeValue = entry.leading + String(message.translations[index]) + entry.trailing;
          }
        }
        showNotice("网页翻译完成");
        pageNodes = [];
      } else if (message.type === "translationError") {
        showNotice("网页翻译中断，请重试。");
      }
    });
    // Confirm that both the content script and native delegate are alive.
    // Native code will only send translation requests after receiving this.
    port.postMessage({ type: "bridgeReady" });
    port.onDisconnect.addListener(() => {
      if (nativePort === port) nativePort = null;
      // GeckoView can finish installing the built-in extension after this
      // content script starts. Retry until the native bridge is available.
      setTimeout(connectNativePort, 1000);
    });
  } catch (_) {
    nativePort = null;
    setTimeout(connectNativePort, 1000);
  }
}

connectNativePort();