const labels = key => chrome.i18n.getMessage(key) || key;
const byId = id => document.getElementById(id);
const status = byId('status');
const controls = byId('controls');
const automatic = byId('automatic');
const qr = byId('qr');
const code = byId('code');
const confirmation = byId('confirm');
const askDisconnect = byId('ask-disconnect');
const disconnectResult = byId('disconnect-result');
const buttons = ['open', 'dismiss', 'disconnect', 'ask-disconnect', 'cancel', 'copy'].map(byId);
const unavailableReasons = new Map([
  ['network', 'networkHelp'], ['pairStore', 'storeHelp'], ['listener', 'listenerHelp']
]);
let mutation = false;
let checking = false;
let revision = 0;

for (const element of document.querySelectorAll('[data-text]')) {
  element.textContent = labels(element.dataset.text);
}
document.documentElement.lang = chrome.i18n.getUILanguage();
code.setAttribute('aria-label', labels('code'));
askDisconnect.setAttribute('aria-label', labels('disconnect'));
askDisconnect.title = labels('disconnect');
qr.alt = labels('qrAlt');
status.textContent = labels('connecting');

function request(op, enabled) {
  return new Promise(resolve => {
    const payload = op === 'setAutomatic' ? {op, enabled} : {op};
    try {
      chrome.runtime.sendMessage(payload, result => {
        if (chrome.runtime.lastError || !result) resolve({ok: false, unavailable: true});
        else resolve(result);
      });
    } catch {
      resolve({ok: false, unavailable: true});
    }
  });
}

function updateControls() {
  automatic.disabled = mutation;
  for (const button of buttons) button.disabled = mutation;
}

function showConfirmation(visible) {
  confirmation.hidden = !visible;
  askDisconnect.setAttribute('aria-expanded', String(visible));
}

function render(result) {
  if (!result.ok) {
    const starting = result.reason === 'starting';
    showConfirmation(false);
    status.textContent = labels(starting ? 'connecting' : 'unavailable');
    controls.hidden = true;
    const setup = byId('setup');
    setup.textContent = labels(unavailableReasons.get(result.reason) || 'setup');
    setup.hidden = starting;
    return;
  }
  automatic.checked = result.automatic === true;
  byId('automation-help').hidden = result.reason !== 'automation';
  const incoming = result.incoming;
  const incomingUrl = typeof incoming?.url === 'string' ? incoming.url : '';
  const incomingTitle = typeof incoming?.title === 'string' ? incoming.title : '';
  byId('incoming').hidden = !incomingUrl;
  byId('incoming-title').textContent = (incomingTitle || incomingUrl).slice(0, 512);
  byId('incoming-url').textContent = incomingUrl.slice(0, 2048);
  const pairCode = typeof result.code === 'string' ? result.code.slice(0, 512) : '';
  if (code.value !== pairCode) code.value = pairCode;
  byId('code-options').hidden = !pairCode;
  askDisconnect.hidden = !pairCode;
  if (!pairCode) showConfirmation(false);
  const png = result.qrPng;
  const hasQR = typeof png === 'string' && png.length < 700000 && /^iVBORw0KGgo[A-Za-z0-9+/]*={0,2}$/.test(png);
  if (hasQR) {
    const source = `data:image/png;base64,${png}`;
    if (qr.getAttribute('src') !== source) qr.src = source;
  } else {
    qr.removeAttribute('src');
  }
  qr.hidden = !hasQR;
  status.textContent = result.address ? `${labels('ready')} · ${String(result.address).slice(0, 80)}` : labels('ready');
  controls.hidden = false;
  byId('setup').hidden = true;
  updateControls();
}

async function refresh() {
  if (mutation || checking) return;
  checking = true;
  const requestedRevision = revision;
  try {
    const result = await request('status');
    if (mutation || requestedRevision !== revision) return;
    render(result);
  } finally {
    checking = false;
  }
}

async function perform(op, enabled) {
  if (mutation) return;
  mutation = true;
  revision++;
  updateControls();
  try {
    const result = await request(op, enabled);
    const current = await request('status');
    render(current);
    if (op === 'reset') {
      disconnectResult.textContent = labels(result.ok ? 'disconnected' : 'disconnectFailed');
    } else if (!result.ok && current.ok) {
      status.textContent = labels(result.unavailable ? 'unavailable' : 'failed');
    }
  } finally {
    mutation = false;
    updateControls();
  }
}

automatic.addEventListener('change', () => perform('setAutomatic', automatic.checked));
byId('open').addEventListener('click', () => perform('openIncoming'));
byId('dismiss').addEventListener('click', () => perform('dismissIncoming'));
askDisconnect.addEventListener('click', () => {
  const opening = confirmation.hidden;
  showConfirmation(opening);
  if (opening) {
    disconnectResult.textContent = '';
    byId('cancel').focus();
  }
});
byId('cancel').addEventListener('click', () => {
  showConfirmation(false);
  askDisconnect.focus();
});
document.addEventListener('keydown', event => {
  if (event.key !== 'Escape' || confirmation.hidden || mutation) return;
  event.preventDefault();
  showConfirmation(false);
  askDisconnect.focus();
});
byId('disconnect').addEventListener('click', async () => {
  showConfirmation(false);
  byId('copy-result').textContent = '';
  await perform('reset');
  if (!controls.hidden && !askDisconnect.hidden) askDisconnect.focus();
});
byId('copy').addEventListener('click', async () => {
  let copied = false;
  if (navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(code.value);
      copied = true;
    } catch { /* Leave the code selected for manual copy. */ }
  }
  if (!copied) {
    code.focus();
    code.select();
  }
  byId('copy-result').textContent = labels(copied ? 'copied' : 'copyManually');
});

refresh();
const interval = setInterval(refresh, 3000);
window.addEventListener('pagehide', () => clearInterval(interval), {once: true});
