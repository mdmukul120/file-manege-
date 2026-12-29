# Browser AI Chat

A static, backend-free chat demo using **SmolLM2-135M-Instruct** and **Transformers.js**.

## Run locally

From the repository root:

```bash
python3 -m http.server 8000 --directory web
```

Open the local preview in a modern browser. Do not open `index.html` with `file://`; ES modules and the worker need an HTTP server.

## GitHub Pages

The included `.github/workflows/pages.yml` uploads only the `web/` directory as a static site.

1. In repository **Settings → Pages**, choose **GitHub Actions** as the source.
2. Push to `main`/`master`, or run the **Deploy Browser AI Chat** workflow manually from the Actions tab.
3. Open the GitHub Pages URL shown in the workflow.

No build step or API key is required.

## How it works

- `index.html`, `styles.css`, and `app.js` provide the static interface.
- `worker.js` loads `@huggingface/transformers@3.8.1` from jsDelivr and runs inference in a Web Worker.
- The model is downloaded from Hugging Face on first use and cached by the browser.
- WebGPU with 4-bit quantization is tried first when available; otherwise the app falls back to WASM with 8-bit quantization.
- Prompts are not sent to a chat API or backend. They are processed by the model on the user's device.

## Limitations

- The first model download can be large and may take several minutes.
- CPU/WASM inference and mobile devices can be slow.
- SmolLM2-135M-Instruct primarily understands English; answers may be inaccurate or repetitive.
- BanglaGPT-Pro is a larger Bengali/English option, but its approximately 1.3 GB quantized file makes browser loading and CPU inference difficult on low-resource devices.
- GitHub Pages hosts the app, but it does not execute the AI model.
