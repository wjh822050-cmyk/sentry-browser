let pageNodes = [];
let backgroundReady = false;
let backgroundPort = null;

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

function sendToNative(payload) {
  if (!backgroundPort) {
    showNotice("翻译后台尚未建立连接，请稍后重试。");
    return;
  }
  try { backgroundPort.postMessage(payload); }
  catch (error) { showNotice("翻译后台通信失败：" + String(error)); }
}

function describeNode(node) {
  const parts = [];
  let element = node.parentElement;
  while (element && element !== document.body && parts.length < 6) {
    let part = element.tagName.toLowerCase();
    if (element.id) part += "#" + element.id;
    else if (element.classList && element.classList.length) part += "." + [...element.classList].slice(0, 2).join(".");
    const parent = element.parentElement;
    if (parent) {
      const sameTag = [...parent.children].filter(child => child.tagName === element.tagName);
      if (sameTag.length > 1) part += `:nth-of-type(${sameTag.indexOf(element) + 1})`;
    }
    parts.unshift(part);
    element = parent;
  }
  return "body > " + parts.join(" > ") + " > #text";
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
    const leading = raw.match(/^\\s*/)?.[0] || "";
    const trailing = raw.match(/\\s*$/)?.[0] || "";
    pageNodes.push({ node, leading, trailing, location: describeNode(node) });
    texts.push(value);
    total += value.length;
  }
  return texts;
}

function handleNativeMessage(payload) {
  if (!payload || typeof payload !== "object") return;
  if (payload.type === "nativeReady") {
    backgroundReady = true;
    sendToNative({ type: "bridgeReady" });
    showNotice("翻译组件连接成功");
  } else if (payload.type === "translatePage") {
    if (!backgroundReady) {
      showNotice("翻译后台尚未连接，请稍后重试。");
      return;
    }
    const texts = collectPageText();
    if (!texts.length) {
      showNotice("当前网页没有找到可翻译的正文。");
      return;
    }
    sendToNative({ type: "pageText", texts, locations: pageNodes.map(entry => entry.location) });
    showNotice("正在翻译网页内容…");
  } else if (payload.type === "translated" && Array.isArray(payload.translations)) {
    const count = Math.min(pageNodes.length, payload.translations.length);
    for (let index = 0; index < count; index++) {
      const entry = pageNodes[index];
      if (entry && entry.node && entry.node.isConnected) {
        entry.node.nodeValue = entry.leading + String(payload.translations[index]) + entry.trailing;
      }
    }
    showNotice("网页翻译完成");
    pageNodes = [];
  } else if (payload.type === "translationError") {
    showNotice("网页翻译中断，请重试。");
  } else if (payload.type === "bridgeHandshakeTimeout" || payload.type === "bridgeConnectError" || payload.type === "bridgeDisconnected") {
    const reason = payload.type === "bridgeHandshakeTimeout" ? "原生消息握手超时" : payload.type === "bridgeConnectError" ? "连接 Android 原生端失败" : "原生消息端口断开";
    sendToNative({ type: "bridgeDiagnostic", reason, detail: payload.error || "无附加错误信息", stage: payload.type });
    showNotice(reason + (payload.error ? "：" + payload.error : ""));
  }
}

backgroundPort = browser.runtime.connect({ name: "sentry-page-translation" });
backgroundPort.onMessage.addListener(message => {
  if (message && message.type === "fromNative") handleNativeMessage(message.payload);
});
backgroundPort.onDisconnect.addListener(() => {
  backgroundReady = false;
  backgroundPort = null;
  showNotice("翻译后台连接已断开，请刷新网页重试。");
});

showNotice("翻译脚本已启动，正在等待后台通信…");
