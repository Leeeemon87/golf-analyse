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
- `POST /analyze?pro=Rory%20McIlroy`
  - multipart field: `video`
  - `pro` can be `Nelly Korda`, `Rory McIlroy`, or `Tiger Woods`.

The backend returns the selected swing frames, biomechanics, scores, a sequence summary image, and per-position comparison advice.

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

The cropper supports sequence grids. Current defaults are:

- Rory McIlroy: four `1 x 3` part images, 12 total positions
- Tiger Woods: `1 x 6`
- Nelly Korda: `1 x 6`
- Annika Sorenstam: local `1 x 8` when `sequence.jpg/png` is present
- Stuart Appleby: local `1 x 8` when `sequence.jpg/png` is present
- Ernie Els: source page configured, local image recommended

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
