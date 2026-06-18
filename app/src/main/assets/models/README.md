# Road Sign Detection Model

This folder contains the YOLO model and class names used for real-time UAE road sign detection.

## Files

- `road_signs.tflite` - Converted YOLO model (you must add this manually, see below)
- `classes.txt` - 82 UAE road sign class names (one per line, in YOLO class ID order)

## Model Conversion (Manual Step)

The original model `best.pt` (PyTorch format) cannot run on Android directly. You must convert it to TFLite format.

### Prerequisites

```bash
pip install ultralytics
```

### Conversion Command

Run this on your development machine where `best.pt` is located:

```bash
cd D:\FIGMA_paveagent_december_2025\Paveagentmobileapp

# Recommended: INT8 quantization with 320x320 input (smallest, fastest)
yolo export model=best.pt format=tflite int8=True imgsz=320

# Alternative: FP16 if INT8 accuracy is insufficient
# yolo export model=best.pt format=tflite half=True imgsz=320

# Alternative: Higher resolution if accuracy needed
# yolo export model=best.pt format=tflite int8=True imgsz=416
```

### After Conversion

1. The export creates a folder like `best_saved_model/` containing `best_int8.tflite`
2. Copy the `.tflite` file to this folder and rename it:
   ```
   copy best_saved_model\best_int8.tflite app\src\main\assets\models\road_signs.tflite
   ```

### Expected Model Sizes

| Variant | Size | Inference (CPU) | Inference (GPU) |
|---------|------|-----------------|-----------------|
| INT8 320x320 | ~15-25 MB | ~80-120ms | ~30-50ms |
| FP16 320x320 | ~30-50 MB | ~150-250ms | ~50-100ms |

## Input/Output Format

The `YoloDetector` expects:

- **Input**: 320x320 RGB image, normalized to 0-1 range
- **Output**: YOLOv8 format `[1, 4 + num_classes, num_boxes]` where:
  - First 4 values per box: `cx, cy, w, h` (normalized)
  - Remaining values: per-class confidence scores
- **Classes**: 82 (matching `classes.txt`)

If your model has a different output shape, adjust `YoloDetector.postprocessOutputs()` accordingly.

## Testing on Real Devices

After installing the APK on a target device, verify these behaviors:

### 1. Model Loads Successfully

Filter logcat by `YoloDetector`:

```bash
adb logcat -s YoloDetector:I
```

Expected output:

```
I/YoloDetector: Loaded 82 class names from models/classes.txt
I/YoloDetector: Using GPU delegate                       <-- or NNAPI / CPU
I/YoloDetector: Model output: [1, 86, 2100] (numBoxes=2100, numClasses=82, transposed=false)
```

If you see `All backends failed`, the model is incompatible. Try re-exporting with FP16 instead of INT8.

### 2. CameraX 4-Use-Case Binding

Filter by `SurveyForegroundService`:

```bash
adb logcat -s SurveyForegroundService:I
```

Look for one of:

```
I/SurveyForegroundService: Bound 4 use cases: Preview + ImageCapture + VideoCapture + ImageAnalysis
I/SurveyForegroundService: Bound 3 use cases: Preview + ImageCapture + VideoCapture
```

The 3-use-case message means the device cannot run real-time detection during video recording. Detection will still annotate captured images.

### 3. Inference Latency Benchmark

Run `DetectionBenchmark.run(detector, 100)` in a debug build and check the log:

```
Bench[Pixel 6, sdk=33, backend=GPU] cold=180ms, mean=42.3ms, p95=58ms, min=28ms, max=110ms, n=100, dets=12 (first=3)
```

**Targets:**
- GPU backend: mean < 50ms (20+ FPS)
- NNAPI: mean < 100ms (10+ FPS)
- CPU: mean < 200ms (5+ FPS)

### 4. Detection Quality

Drive past known signs and verify:
- Bounding boxes appear on the correct sign
- Class label is correct (or close)
- Confidence is above your threshold
- Detection persists for at least 1 second as you approach

If detections are jumpy or low-confidence, try:
- Re-export the model with higher resolution (`imgsz=416` or `imgsz=640`)
- Lower the minimum confidence in Settings (default 50%)

### 5. Output Files

After a survey ends, check `surveys/<surveyId>/`:
- `metadata.json` - existing GPS/IRI data
- `detections.json` - new, contains all detection rows
- `images/img_*.jpg` - JPEGs with bounding boxes burned in (if signs were present)

Tap "EXPORT DETECTIONS (CSV)" in Survey History to produce a CSV that opens directly in Excel.

