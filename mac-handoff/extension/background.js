const hostName = 'app.searchbridge.handoff';
const operations = new Set(['status', 'setAutomatic', 'reset', 'openIncoming', 'dismissIncoming']);
const requests = new Map();
const runtime = chrome.runtime;
const popupUrl = runtime.getURL('popup.html');
let nativePort;
let nextId = 0;
let retry;
let retryDelay = 2000;

function retryConnection() {
  if (retry !== undefined) return;
  retry = setTimeout(() => {
    retry = undefined;
    connect();
  }, retryDelay);
  retryDelay = Math.min(60000, retryDelay * 2);
}

function connect() {
  if (nativePort) return nativePort;
  let port;
  try {
    port = runtime.connectNative(hostName);
    clearTimeout(retry);
    retry = undefined;
    nativePort = port;
    port.onMessage.addListener(message => {
      if (port !== nativePort || !message || typeof message.ok !== 'boolean') return;
      retryDelay = 2000;
      const request = requests.get(message.id);
      if (!request) return;
      requests.delete(message.id);
      clearTimeout(request.timer);
      request.send(message);
    });
    port.onDisconnect.addListener(() => {
      // Read lastError in its callback without logging host data or local paths.
      void runtime.lastError;
      if (port !== nativePort) return;
      nativePort = undefined;
      for (const request of requests.values()) {
        clearTimeout(request.timer);
        request.send({ok: false, unavailable: true});
      }
      requests.clear();
      retryConnection();
    });
    // Search opens the underlying native pipe when its port first sends a message.
    port.postMessage({id: 0, op: 'status'});
    return port;
  } catch {
    nativePort = undefined;
    try { port?.disconnect(); } catch { /* Already closed. */ }
    retryConnection();
    return undefined;
  }
}

runtime.onMessage.addListener((message, sender, send) => {
  // Only the toolbar popup may ask the host to open pages or change pairing.
  const popup = sender.url ? sender.url === popupUrl
    : typeof runtime.id === 'string' && sender.id === runtime.id && !sender.tab;
  if (!popup || !message || !operations.has(message.op)) return false;
  if (message.op === 'setAutomatic' && typeof message.enabled !== 'boolean') return false;
  const port = connect();
  if (!port || requests.size >= 8) {
    send({ok: false, unavailable: true});
    return false;
  }
  const id = ++nextId;
  const body = {id, op: message.op};
  if (message.op === 'setAutomatic') body.enabled = message.enabled;
  const timer = setTimeout(() => {
    requests.delete(id);
    send({ok: false, unavailable: true});
  }, 8000);
  requests.set(id, {send, timer});
  try {
    port.postMessage(body);
  } catch {
    requests.delete(id);
    clearTimeout(timer);
    send({ok: false, unavailable: true});
    return false;
  }
  return true;
});

// A native port keeps the helper alive when the toolbar popup closes.
runtime.onStartup?.addListener(connect);
runtime.onInstalled?.addListener(connect);
connect();
