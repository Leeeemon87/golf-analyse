# Golf Analyzer Backend

Local analysis service for the Android emulator frontend.

## Run

```powershell
cd C:\Users\Administrator\AndroidStudioProjects\golf2
python -m venv .venv
.\.venv\Scripts\activate
python -m pip install --upgrade pip
pip install -r backend\requirements.txt
python -m uvicorn backend.app.main:app --host 0.0.0.0 --port 8000 --reload
```

If you installed into Anaconda `base` by accident, create the venv above and reinstall there. Mixing TensorFlow packages into `base` can leave `tensorflow` importable but without `tf.lite`. This backend now uses Google's LiteRT package on Windows, so full TensorFlow is not required.

The Android emulator reaches this service at `http://10.0.2.2:8000`.

## API

- `GET /health`
- `GET /training-advice/status`
- `POST /training-advice`
  - Uses the local Qwen2.5 0.5B GGUF model to turn measured phase/tempo data
    and deterministic drills into concise Chinese coaching advice.
  - Automatically falls back to the supplied rule-based drills if the model
    or runtime is unavailable, so the training page never depends on generative
    inference to open.
- `POST /analyze?pro=Rory%20McIlroy`
  - multipart field: `video`
  - `pro` can be any supported player in `PRO_STANDARDS`.
- `POST /pro-reference?pro=Rory%20McIlroy&mode=video`
  - multipart field: `file`
  - `mode=image` imports an eight-frame sequence image.
  - `mode=video` extracts eight standard action stills from a pro swing video.

The backend returns the selected swing frames, biomechanics, scores, a sequence summary image, and per-position comparison advice.

## Local Training-Advice Model

The optional training adviser runs fully on the local computer. It uses the
official Apache-2.0-licensed
`Qwen/Qwen2.5-0.5B-Instruct-GGUF` model with the `Q4_K_M` quantization. The model
file is stored at:

```text
backend/models/qwen2.5-0.5b-instruct-q4_k_m.gguf
```

Install the official `llama.cpp` Windows runtime once:

```powershell
winget install --id ggml.llamacpp --exact --source winget
```

Starting the FastAPI service is unchanged. On the first `/training-advice`
request, the backend launches `llama-server` on localhost port `8091`, waits for
the model to become ready, and then calls its OpenAI-compatible chat endpoint.
The default configuration is CPU-friendly: 2,048-token context, batch size 256,
one parallel request, and up to eight CPU threads.

To use a different local model or port:

```powershell
$env:GOLF_TRAINING_MODEL_PATH = "D:\models\another-model.gguf"
$env:GOLF_LLAMA_SERVER_URL = "http://127.0.0.1:8092"
python -m uvicorn backend.app.main:app --host 0.0.0.0 --port 8000
```

The model is an explanation layer, not a scoring layer. It receives only the
authoritative session score, phase scores, tempo result, and rule-based drills.
Its prompt forbids invented measurements and medical diagnosis and generates
only one short priority summary plus up to two focus reasons. Concrete actions,
repetition counts, and the warm-up/safety note always come from deterministic
application logic. This smaller output reduced the verified real Android
request to 7.4-8.7 seconds on the Ryzen 9 5900HX development computer.

Key-frame extraction uses the `wrist-trajectory-v2` pipeline. It preserves the source aspect ratio with letterboxing, maps normalized model coordinates back to the original frame, detects address/top/transition/impact/finish from the wrist trajectory, and keeps all selected phase times inside one monotonic swing window. API responses include `analysisDiagnostics` with the detected anchors and selected timestamps for verification.

Posture scoring uses `phase-reference-v4+sequence-consistency-v1`. Every selected frame is compared with the matching professional phase after torso-scale and aspect-ratio normalization. Static technique combines body-landmark shape (55%), joint angles (30%), and phase-relative biomechanics (15%). Detection quality no longer awards technique points; it controls measurement reliability and total-score weighting instead. Adjacent-phase joint-angle changes contribute 12-20% of phases after the first, so frozen, duplicated, or incorrectly ordered poses cannot score like a coherent swing. Horizontal mirroring supports left-handed swings. A broad 2-D plausibility score is used only when no real local reference frame exists.

`totalScore` is the authoritative session score. Clients must not replace it with the arithmetic mean of phase scores because the session score includes phase importance, reliability, and robust Huber weighting. History trends and personal baselines must only compare records with the same `analysisDiagnostics.algorithmVersion` and professional reference.

Phase targets are stabilized globally before frame extraction. Each target receives a non-overlapping time cell bounded by the midpoints to neighboring targets, preventing independent local searches from selecting crossed or duplicate nodes. The total is a robust weighted result: transition/impact phases carry more importance than early static setup frames, unreliable phases are downweighted, and a Huber factor limits a single bad node without hiding the per-phase weakness. `analysisDiagnostics.scoreAggregation` exposes the raw mean, weighted mean, robust center, effective phase count, and average reliability.

The response also includes a `tempo` object derived from those anchors. It reports backswing, downswing, transition, follow-through and total swing durations, the backswing-to-downswing ratio, a separate tempo score/rating, and actionable rhythm advice. Tempo is intentionally kept separate from the posture score so a timing result does not silently change the biomechanics grade.

New analyses also return a `scoreSummary` object. It makes the result auditable without changing the posture score:

```json
{
  "confidence": 95.4,
  "confidenceLevel": "高",
  "phaseSpread": 23.0,
  "consistencyScore": 84.1,
  "referenceCoverage": 1.0,
  "analyzedPhaseCount": 12,
  "strongestPhase": {"phase": "P01", "chineseName": "瞄准站位", "score": 84.0},
  "weakestPhase": {"phase": "P04", "chineseName": "半程上杆", "score": 61.0},
  "components": {
    "poseSimilarity": 74.0,
    "jointAngles": 73.0,
    "biomechanics": 67.0,
    "detectionQuality": 100.0,
    "sequenceConsistency": 64.7
  }
}
```

Reliability confidence combines swing-anchor confidence (35%), average stage measurement reliability (35%), professional-reference coverage (20%), and analyzed-position coverage (10%). Phase consistency is `100 - 2.5 × population standard deviation`, clamped to 0-100. These fields explain whether the analysis input was reliable; reliability changes a phase's influence on the total but never adds technique points to that phase.

Uploaded user swing videos are kept under:

```text
backend/assets/uploaded_videos/user_swings/
```

Imported professional reference source media is kept under each player:

```text
backend/assets/pro_refs/<player_slug>/source_media/
```

## Pro Reference Images

The service can use licensed real swing reference images when they are available locally:

```text
backend/assets/pro_refs/rory_mcilroy/sequence.jpg
backend/assets/pro_refs/rory_mcilroy/SETUP.jpg
backend/assets/pro_refs/rory_mcilroy/IMPACT.jpg
backend/assets/pro_refs/tiger_woods/sequence.jpg
backend/assets/pro_refs/nelly_korda/sequence.jpg
```

If `sequence.jpg` exists, the backend crops the matching stage. If a specific stage image such as `IMPACT.jpg` exists, it takes priority. Without local files, the backend falls back to a generated pose reference. Runtime remote image downloads are intentionally disabled for speed.

The app can also import professional reference media directly. Image mode stores the selected sequence image and crops it into eight positions. Video mode uses the same timeline/key-frame analysis as uploaded swing videos, saves `P01.jpg` through `P08.jpg`, writes a generated `sequence.jpg`, and stores `reference_meta.json` so later analyses use the imported eight-position reference.

The cropper supports sequence grids. Current defaults are:

- Rory McIlroy: four `1 x 3` part images, 12 total positions
- Tiger Woods: `1 x 6`
- Nelly Korda: `1 x 6`
- Annika Sorenstam: local `1 x 8` when `sequence.jpg/png` is present
- Stuart Appleby: local `1 x 8` when `sequence.jpg/png` is present
- Ernie Els: source page configured, local image recommended
- Tommy Fleetwood: default `1 x 8` video-reference option
- Adam Scott: default `1 x 8` video-reference option
- Justin Rose: default `1 x 8` video-reference option

To change a layout, edit `PRO_SEQUENCE_REFS` in `backend/app/main.py` and set `frames`, `rows`, `cols`, and optional `order`.

To import an image file:

```powershell
python backend\tools\import_pro_reference.py rory C:\path\to\rory_sequence.jpg
python backend\tools\import_pro_reference.py tiger C:\path\to\tiger_sequence.jpg
python backend\tools\import_pro_reference.py nelly C:\path\to\nelly_sequence.jpg
python backend\tools\import_pro_reference.py annika C:\path\to\annika_sequence.jpg
python backend\tools\import_pro_reference.py stuart C:\path\to\stuart_sequence.jpg
python backend\tools\import_pro_reference.py ernie C:\path\to\ernie_sequence.jpg
```
