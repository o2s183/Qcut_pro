package com.mountreachsolution.qcut;



import android.Manifest;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;


import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private PreviewView previewView;
    private ImageView hairOverlay;
    private Button btn1, btn2, btn3;
    private Executor analysisExecutor;
    private FaceDetector detector;
    private int selectedHairRes = 0;

    private final ActivityResultLauncher<String> requestPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (isGranted) startCamera();
                else Toast.makeText(this, "Camera permission required", Toast.LENGTH_SHORT).show();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main2);

        previewView = findViewById(R.id.previewView);
        hairOverlay = findViewById(R.id.hairOverlay);
        btn1 = findViewById(R.id.btnHair1);
        btn2 = findViewById(R.id.btnHair2);
        btn3 = findViewById(R.id.btnHair3);

        analysisExecutor = Executors.newSingleThreadExecutor();

        // Configure ML Kit face detector (fast, real-time)
        FaceDetectorOptions options =
                new FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                        .enableTracking()
                        .build();
        detector = FaceDetection.getClient(options);

        btn1.setOnClickListener(v -> selectHair(R.drawable.hair1));
        btn2.setOnClickListener(v -> selectHair(R.drawable.hair2));
        btn3.setOnClickListener(v -> selectHair(R.drawable.hair3));

        // Request permission and start
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void selectHair(int resId) {
        selectedHairRes = resId;
        hairOverlay.setImageResource(resId);
        hairOverlay.setVisibility(View.VISIBLE);
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
                ProcessCameraProvider.getInstance(this);
        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = cameraProviderFuture.get();
                bindPreviewAndAnalysis(cameraProvider);
            } catch (ExecutionException | InterruptedException e) {
                e.printStackTrace();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindPreviewAndAnalysis(ProcessCameraProvider cameraProvider) {
        cameraProvider.unbindAll();

        Preview preview = new Preview.Builder()
                .setTargetResolution(new Size(1280, 720))
                .build();

        CameraSelector cameraSelector = new CameraSelector.Builder()
                .requireLensFacing(CameraSelector.LENS_FACING_FRONT)
                .build();

        preview.setSurfaceProvider(previewView.getSurfaceProvider());

        ImageAnalysis imageAnalysis =
                new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setTargetResolution(new Size(1280, 720))
                        .build();

        imageAnalysis.setAnalyzer(analysisExecutor, imageProxy -> {
            processImageProxy(imageProxy);
        });

        Camera camera = cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis);
    }

    private void processImageProxy(ImageProxy imageProxy) {
        @androidx.annotation.Nullable
        android.media.Image mediaImage = imageProxy.getImage();
        if (mediaImage != null) {
            int rotationDegrees = imageProxy.getImageInfo().getRotationDegrees();
            InputImage image = InputImage.fromMediaImage(mediaImage, rotationDegrees);

            detector.process(image)
                    .addOnSuccessListener(this::onFacesDetected)
                    .addOnFailureListener(Throwable::printStackTrace)
                    .addOnCompleteListener(task -> imageProxy.close());
        } else {
            imageProxy.close();
        }
    }

    private void onFacesDetected(List<Face> faces) {
        if (faces == null || faces.isEmpty() || selectedHairRes == 0) {
            runOnUiThread(() -> hairOverlay.setVisibility(View.GONE));
            return;
        }

        Face face = faces.get(0);
        Rect boundingBox = face.getBoundingBox();

        final int previewViewWidth = previewView.getWidth();
        final int previewViewHeight = previewView.getHeight();
        if (previewViewWidth == 0 || previewViewHeight == 0) {
            return;
        }

        float imageWidth = 1280f;
        float imageHeight = 720f;

        float scaleX = (float) previewViewWidth / imageHeight;
        float scaleY = (float) previewViewHeight / imageWidth;

        float left = boundingBox.left;
        float top = boundingBox.top;
        float right = boundingBox.right;
        float bottom = boundingBox.bottom;

        float mappedCenterX = (imageWidth - (left + right) / 2f) * scaleX; // mirrored
        float mappedCenterY = (top + bottom) / 2f * scaleY;

        float faceWidth = (right - left) * scaleX;
        float faceHeight = (bottom - top) * scaleY;

        runOnUiThread(() -> {
            if (hairOverlay.getVisibility() != View.VISIBLE)
                hairOverlay.setVisibility(View.VISIBLE);

            hairOverlay.setScaleX(1f);
            hairOverlay.setScaleY(1f);

            hairOverlay.setImageResource(selectedHairRes);
            hairOverlay.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            int hairIntrinsicW = hairOverlay.getDrawable().getIntrinsicWidth();
            int hairIntrinsicH = hairOverlay.getDrawable().getIntrinsicHeight();

            if (hairIntrinsicW <= 0 || hairIntrinsicH <= 0) return;

            // Smaller width factor for better head fit
            float widthFactor = 1.28f; // was 1.55f
            float desiredHairWidth = faceWidth * widthFactor;
            float scale = desiredHairWidth / hairIntrinsicW;

            float hairWidthPx = hairIntrinsicW * scale;
            float hairHeightPx = hairIntrinsicH * scale; // keep aspect ratio

            float hairLeft = mappedCenterX - hairWidthPx / 2f;

            // Top of detected face
            float faceTop = mappedCenterY - faceHeight / 2f;

            // Smaller upward offset so it fits scalp line
            float verticalOffsetFactor = 0.50f; // was 0.58f
            float hairTop = faceTop - (faceHeight * verticalOffsetFactor);

            Matrix matrix = new Matrix();
            matrix.postScale(-scale, scale); // mirror for front camera

            float translateX = hairLeft + hairWidthPx;
            float translateY = hairTop;

            matrix.postTranslate(translateX, translateY);
            hairOverlay.setImageMatrix(matrix);

            hairOverlay.getLayoutParams().width = previewViewWidth;
            hairOverlay.getLayoutParams().height = previewViewHeight;
            hairOverlay.requestLayout();
        });
    }



    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (detector != null) {
            detector.close();
        }
    }
}