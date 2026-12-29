const MODEL_KEY = new URL(self.location.href).searchParams.get('model') === 'bangla' ? 'bangla' : 'smollm';
const MODELS = {
  smollm: {
    id: 'HuggingFaceTB/SmolLM2-135M-Instruct',
    label: 'SmolLM2',
    systemPrompt: 'You are a helpful assistant. Answer clearly and concisely. Use the same language as the user when possible.',
    maxNewTokens: 128,
    repetitionPenalty: 1.0,
    allowWebGPU: true,
  },
  bangla: {
    id: 'emonHasan01/BanglaGPT-Pro-ONNX',
    label: 'BanglaGPT-Pro',
    systemPrompt: 'আপনি একজন সহায়ক সহকারী। সবসময় স্পষ্ট ও সঠিক বাংলায় উত্তর দিন।',
    maxNewTokens: 220,
    repetitionPenalty: 1.1,
    // The official browser demo uses the quantized WASM pipeline.
    allowWebGPU: false,
  },
};
const MODEL = MODELS[MODEL_KEY];
const TRANSFORMERS_URL = 'https://cdn.jsdelivr.net/npm/@huggingface/transformers@3.8.1';

let generator = null;
let activeDevice = null;
let loadingPromise = null;
let conversation = [];

function notify(message) {
  self.postMessage({ type: 'status', message });
}

async function getExecutionCandidates() {
  const candidates = [];
  const gpu = self.navigator?.gpu;

  if (MODEL.allowWebGPU && gpu) {
    try {
      const adapter = await gpu.requestAdapter();
      if (adapter) {
        candidates.push({ device: 'webgpu', dtype: 'q4', label: 'WebGPU' });
      }
    } catch (error) {
      console.warn('WebGPU is unavailable; using WASM instead.', error);
    }
  }

  // q8 maps to model_quantized.onnx, which both models provide.
  candidates.push({ device: 'wasm', dtype: 'q8', label: 'WASM (CPU)' });
  return candidates;
}

async function loadModel() {
  if (generator) return activeDevice;
  if (loadingPromise) return loadingPromise;

  loadingPromise = (async () => {
    notify(`Loading ${MODEL.label} and Transformers.js…`);
    const { pipeline, env } = await import(TRANSFORMERS_URL);

    // A single WASM thread works on GitHub Pages without special COOP/COEP headers.
    if (env.backends.onnx?.wasm) {
      env.backends.onnx.wasm.numThreads = 1;
    }
    env.allowLocalModels = false;
    env.allowRemoteModels = true;

    const candidates = await getExecutionCandidates();
    let lastError = null;

    for (const candidate of candidates) {
      try {
        notify(`Loading ${MODEL.label} with ${candidate.label}…`);
        const instance = await pipeline('text-generation', MODEL.id, {
          device: candidate.device,
          dtype: candidate.dtype,
          progress_callback: (progress) => {
            if (progress.status === 'progress' && typeof progress.progress === 'number') {
              const file = progress.file?.split('/').pop() || 'model';
              self.postMessage({
                type: 'progress',
                progress: Math.round(progress.progress),
                file,
              });
            }
          },
        });

        generator = instance;
        activeDevice = candidate;
        return candidate;
      } catch (error) {
        lastError = error;
        console.warn(`Could not load ${MODEL.label} with ${candidate.label}.`, error);
        notify(`${candidate.label} failed; trying the next option…`);
      }
    }

    throw lastError || new Error(`Could not load ${MODEL.label}.`);
  })();

  try {
    return await loadingPromise;
  } catch (error) {
    loadingPromise = null;
    throw error;
  }
}

function extractGeneratedText(output) {
  const generated = output?.[0]?.generated_text;

  if (Array.isArray(generated)) {
    const lastMessage = generated.at(-1);
    return typeof lastMessage?.content === 'string' ? lastMessage.content.trim() : '';
  }

  // This fallback keeps the app compatible with string-based pipeline output.
  return typeof generated === 'string' ? generated.trim() : '';
}

async function generate(prompt) {
  if (!generator) throw new Error('Model is not loaded. Load the model first.');
  if (typeof prompt !== 'string' || !prompt.trim()) throw new Error('Prompt cannot be empty.');

  const messages = [
    { role: 'system', content: MODEL.systemPrompt },
    ...conversation.slice(-8),
    { role: 'user', content: prompt.trim() },
  ];

  const output = await generator(messages, {
    max_new_tokens: MODEL.maxNewTokens,
    do_sample: true,
    temperature: 0.7,
    top_p: 0.9,
    repetition_penalty: MODEL.repetitionPenalty,
  });

  const text = extractGeneratedText(output);
  if (!text) throw new Error('The model returned an empty response. Please try again.');

  conversation = [
    ...conversation,
    { role: 'user', content: prompt.trim() },
    { role: 'assistant', content: text },
  ].slice(-12);

  return text;
}

self.onmessage = async (event) => {
  const data = event.data || {};

  try {
    if (data.type === 'load') {
      const device = await loadModel();
      self.postMessage({ type: 'ready', device: device.label, modelLabel: MODEL.label });
    } else if (data.type === 'generate') {
      const text = await generate(data.prompt);
      self.postMessage({ type: 'result', requestId: data.requestId, text });
    } else if (data.type === 'clear') {
      conversation = [];
      self.postMessage({ type: 'cleared' });
    }
  } catch (error) {
    console.error(error);
    self.postMessage({
      type: 'error',
      requestId: data.requestId,
      message: error?.message || String(error),
    });
  }
};
