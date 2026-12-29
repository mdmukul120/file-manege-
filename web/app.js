const form = document.querySelector('#chat-form');
const promptInput = document.querySelector('#prompt');
const messagesElement = document.querySelector('#messages');
const loadButton = document.querySelector('#load-model');
const clearButton = document.querySelector('#clear-chat');
const sendButton = document.querySelector('#send');
const statusPill = document.querySelector('#status-pill');
const modelStatus = document.querySelector('#model-status');
const errorMessage = document.querySelector('#error-message');
const modelSelect = document.querySelector('#model-select');
const modelName = document.querySelector('#model-name');
const modelWarning = document.querySelector('#model-warning');

const params = new URLSearchParams(window.location.search);
const MODEL_KEY = params.get('model') === 'bangla' ? 'bangla' : 'smollm';
const MODEL_DETAILS = {
  smollm: {
    label: 'SmolLM2',
    description: 'SmolLM2 · English (small)',
    warning: 'SmolLM2 প্রধানত English বোঝে; সেরা ফলাফলের জন্য English prompt দিন।',
  },
  bangla: {
    label: 'BanglaGPT-Pro',
    description: 'BanglaGPT-Pro · Bengali (large)',
    warning:
      'BanglaGPT-Pro supports Bengali and English. Its quantized download is about 1.3 GB; desktop is recommended and mobile may run out of memory. This is an experimental large-model option.',
  },
};
const currentModel = MODEL_DETAILS[MODEL_KEY];
modelSelect.value = MODEL_KEY;
modelName.textContent = currentModel.description;
modelWarning.textContent = currentModel.warning;

const workerUrl = new URL('./worker.js', import.meta.url);
workerUrl.searchParams.set('model', MODEL_KEY);
const worker = new Worker(workerUrl, { type: 'module' });

let modelReady = false;
let loading = false;
let busy = false;
let requestCounter = 0;
let activeRequest = null;
let pendingAssistantMessage = null;
let pendingAssistantContent = null;
let deviceLabel = '';
let currentModelLabel = currentModel.label;

function setStatus(text, state = 'idle') {
  statusPill.textContent = text;
  statusPill.dataset.state = state;
}

function setModelStatus(text) {
  modelStatus.textContent = text;
}

function showError(message = '') {
  errorMessage.hidden = !message;
  errorMessage.textContent = message;
}

function scrollToBottom() {
  messagesElement.scrollTop = messagesElement.scrollHeight;
}

function addMessage(role, text) {
  const article = document.createElement('article');
  article.className = `message ${role}`;

  const label = document.createElement('span');
  label.className = 'message-label';
  label.textContent = role === 'user' ? 'You' : 'AI';

  const content = document.createElement('div');
  content.className = 'message-content';
  content.textContent = text;

  article.append(label, content);
  messagesElement.append(article);
  scrollToBottom();

  return { article, content };
}

function updateControls() {
  loadButton.disabled = loading || busy || modelReady;
  loadButton.textContent = modelReady
    ? 'Model ready'
    : loading
      ? 'Loading…'
      : 'Model লোড করুন';
  sendButton.disabled = !modelReady || loading || busy;
  clearButton.disabled = busy;
  promptInput.disabled = busy;
  modelSelect.disabled = loading || busy;
}

function resetPendingMessage() {
  pendingAssistantMessage?.remove();
  pendingAssistantMessage = null;
  pendingAssistantContent = null;
}

worker.addEventListener('message', (event) => {
  const data = event.data || {};

  if (data.type === 'status') {
    if (!modelReady) setModelStatus(data.message);
    return;
  }

  if (data.type === 'progress') {
    if (!modelReady) {
      setModelStatus(`Downloading ${data.file}… ${data.progress}%`);
    }
    return;
  }

  if (data.type === 'ready') {
    modelReady = true;
    loading = false;
    deviceLabel = data.device;
    currentModelLabel = data.modelLabel || currentModelLabel;
    showError();
    setStatus('Model ready', 'ready');
    setModelStatus(`${currentModelLabel} · ${deviceLabel}`);
    updateControls();
    promptInput.focus();
    return;
  }

  if (data.type === 'result') {
    if (data.requestId !== activeRequest) return;

    if (pendingAssistantContent) {
      pendingAssistantContent.textContent = data.text;
      pendingAssistantContent.classList.remove('thinking');
    }
    pendingAssistantMessage = null;
    pendingAssistantContent = null;
    activeRequest = null;
    busy = false;
    setStatus('Model ready', 'ready');
    setModelStatus(`${currentModelLabel} · ${deviceLabel}`);
    updateControls();
    promptInput.focus();
    return;
  }

  if (data.type === 'error') {
    const isGenerationError = data.requestId !== undefined && data.requestId !== null;
    if (isGenerationError && data.requestId !== activeRequest) return;

    if (isGenerationError) {
      resetPendingMessage();
      activeRequest = null;
      busy = false;
      setStatus(modelReady ? 'Model ready' : 'Error', modelReady ? 'ready' : 'error');
    } else {
      loading = false;
      modelReady = false;
      setStatus('Error', 'error');
    }

    showError(data.message || 'Something went wrong. Please try again.');
    setModelStatus(modelReady ? `${currentModelLabel} · ${deviceLabel}` : 'Model could not be loaded. Try again.');
    updateControls();
    return;
  }

  if (data.type === 'cleared') {
    showError();
  }
});

worker.addEventListener('error', (event) => {
  loading = false;
  busy = false;
  modelReady = false;
  activeRequest = null;
  resetPendingMessage();
  showError(event.message || 'The AI worker could not start. Check your connection and reload.');
  setStatus('Error', 'error');
  setModelStatus('Model could not be loaded. Try again.');
  updateControls();
});

loadButton.addEventListener('click', () => {
  if (modelReady || loading) return;

  showError();
  loading = true;
  setStatus('Loading model', 'loading');
  setModelStatus(`Loading ${currentModelLabel}…`);
  worker.postMessage({ type: 'load' });
  updateControls();
});

form.addEventListener('submit', (event) => {
  event.preventDefault();
  const prompt = promptInput.value.trim();

  if (!prompt || !modelReady || busy || loading) return;

  showError();
  busy = true;
  addMessage('user', prompt);
  const pending = addMessage('assistant', 'Thinking…');
  pendingAssistantMessage = pending.article;
  pendingAssistantContent = pending.content;
  pendingAssistantContent.classList.add('thinking');
  promptInput.value = '';

  const requestId = ++requestCounter;
  activeRequest = requestId;
  setStatus('Generating', 'loading');
  setModelStatus('Generating response on your device…');
  updateControls();
  worker.postMessage({ type: 'generate', prompt, requestId });
});

promptInput.addEventListener('keydown', (event) => {
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault();
    form.requestSubmit();
  }
});

clearButton.addEventListener('click', () => {
  if (busy) return;

  messagesElement.replaceChildren();
  worker.postMessage({ type: 'clear' });
  showError();
  addMessage('assistant', 'Chat cleared. Ask me anything!');
  promptInput.focus();
});

modelSelect.addEventListener('change', () => {
  const url = new URL(window.location.href);
  url.searchParams.set('model', modelSelect.value);
  window.location.assign(url);
});

window.addEventListener('beforeunload', () => worker.terminate());
updateControls();
