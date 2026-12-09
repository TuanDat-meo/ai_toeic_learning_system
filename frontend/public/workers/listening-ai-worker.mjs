let transformersModPromise = null;
let whisperPromise = null;
let clipPromise = null;
let whisperChain = Promise.resolve();
let clipChain = Promise.resolve();

async function getTransformers() {
  if (!transformersModPromise) {
    transformersModPromise = import(
      'https://cdn.jsdelivr.net/npm/@xenova/transformers@2.17.2'
    ).then((mod) => {
      mod.env.allowLocalModels = false;
      mod.env.useBrowserCache = true;
      if (mod.env?.backends?.onnx?.wasm) {
        mod.env.backends.onnx.wasm.simd = true;
        if (self.crossOriginIsolated) {
          mod.env.backends.onnx.wasm.numThreads = Math.min(
            4,
            self.navigator?.hardwareConcurrency || 2
          );
        }
      }
      return mod;
    }).catch((err) => {
      transformersModPromise = null;
      throw err;
    });
  }
  return transformersModPromise;
}

async function getWhisper() {
  if (!whisperPromise) {
    whisperPromise = getTransformers()
      .then((mod) =>
        mod.pipeline('automatic-speech-recognition', 'Xenova/whisper-tiny.en', {
          quantized: true,
        })
      )
      .catch((err) => {
        whisperPromise = null;
        throw err;
      });
  }
  return whisperPromise;
}

async function getClip() {
  if (!clipPromise) {
    clipPromise = getTransformers()
      .then((mod) =>
        mod.pipeline('zero-shot-image-classification', 'Xenova/clip-vit-base-patch32', {
          quantized: true,
        })
      )
      .catch((err) => {
        clipPromise = null;
        throw err;
      });
  }
  return clipPromise;
}

function enqueueWhisper(fn) {
  const next = whisperChain.then(fn, fn);
  whisperChain = next.catch(() => {});
  return next;
}

function enqueueClip(fn) {
  const next = clipChain.then(fn, fn);
  clipChain = next.catch(() => {});
  return next;
}

self.onmessage = async (event) => {
  const msg = event.data || {};
  const { id, type } = msg;

  try {
    if (type === 'warmup-whisper') {
      await getWhisper();
      if (id !== undefined) self.postMessage({ id, ok: true, result: { ready: true } });
      return;
    }

    if (type === 'warmup-clip') {
      await getClip();
      if (id !== undefined) self.postMessage({ id, ok: true, result: { ready: true } });
      return;
    }

    if (type === 'transcribe') {
      const result = await enqueueWhisper(async () => {
        const transcriber = await getWhisper();
        const opts =
          msg.durationSeconds > 28
            ? { chunk_length_s: 30, stride_length_s: 2, return_timestamps: true }
            : { return_timestamps: true };
        return transcriber(msg.pcmData, opts);
      });
      self.postMessage({ id, ok: true, result });
      return;
    }

    if (type === 'clip') {
      if (typeof self.OffscreenCanvas === 'undefined') {
        throw new Error('OffscreenCanvas unavailable in Worker');
      }
      const result = await enqueueClip(async () => {
        const classifier = await getClip();
        return classifier(msg.imageUrl, msg.candidateLabels);
      });
      self.postMessage({ id, ok: true, result });
      return;
    }

    if (id !== undefined) {
      self.postMessage({ id, ok: false, error: `Unknown worker task: ${type}` });
    }
  } catch (err) {
    if (id !== undefined) {
      self.postMessage({
        id,
        ok: false,
        error: err instanceof Error ? err.message : String(err || 'Worker error'),
      });
    }
  }
};
