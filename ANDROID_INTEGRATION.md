# Android Integration Guide for PaveAgent

This guide explains how to integrate an Android mobile app with the PaveAgent backend for survey data collection, including both image-based crack detection and sensor-based IRI (International Roughness Index) measurements.

> **Last Updated:** December 26, 2025  
> **Integration Type:** Backend API with Supabase Storage

## Supabase Configuration

The following credentials are configured via the Supabase MCP integration:

```kotlin
// Supabase Project Configuration
const val SUPABASE_URL = "https://avqlakqdqmjfwwpvklep.supabase.co"
const val SUPABASE_PUBLISHABLE_KEY = "sb_publishable_F2hK3r0GyCjWzaO51i83sg_3I0CIwmW"

// Legacy anon key (for backward compatibility)
const val SUPABASE_ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImF2cWxha3FkcW1qZnd3cHZrbGVwIiwicm9sZSI6ImFub24iLCJpYXQiOjE3NjYxNzExNjQsImV4cCI6MjA4MTc0NzE2NH0.yps3Xumc1f9TD9gvz-p1ag5q8xNLpVtmV4sEfNI8PQI"

// Backend API URL (configure for your deployment)
const val BACKEND_API_URL = "http://localhost:8001"  // TODO: Update for production
```

## Architecture Overview

The integration follows a **Backend API pattern** where the Android app communicates with the PaveAgent backend, which manages Supabase interactions. Direct Supabase access is used only for Storage (image uploads).

```
┌─────────────────────────────────────────────────────────────────┐
│                        ANDROID APP                              │
├─────────────────────────────────────────────────────────────────┤
│                                                                 │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐             │
│  │  CameraX    │  │    GPS      │  │   Compass   │             │
│  │  (Capture)  │  │  Location   │  │   Heading   │             │
│  └──────┬──────┘  └──────┬──────┘  └──────┬──────┘             │
│         │                │                │                     │
│         └────────────────┼────────────────┘                     │
│                          │                                      │
│         ┌────────────────┼────────────────┐                     │
│         │                │                │                     │
│         ▼                ▼                ▼                     │
│  ┌──────────┐    ┌─────────────┐   ┌──────────────┐            │
│  │ Acceler- │    │   Gyroscope │   │   Magnet-    │            │
│  │  ometer  │    │             │   │   ometer     │            │
│  └────┬─────┘    └──────┬──────┘   └──────┬───────┘            │
│       │                 │                  │                     │
│       └─────────────────┼──────────────────┘                     │
│                         ▼                                        │
│                 ┌─────────────────┐                             │
│                 │    Room DB      │ (Offline Storage)           │
│                 │  - Images       │                             │
│                 │  - Intervals    │                             │
│                 │  - GPS Paths    │                             │
│                 └────────┬────────┘                             │
│                          │                                      │
│                          ▼                                      │
│                 ┌─────────────────┐                             │
│                 │  WorkManager    │ (Background Sync)           │
│                 └────────┬────────┘                             │
│                          │                                      │
└──────────────────────────┼──────────────────────────────────────┘
                           │
                           ▼
        ┌──────────────────┴──────────────────┐
        │                                     │
        ▼                                     ▼
┌───────────────────┐             ┌───────────────────┐
│  Supabase Storage │             │   PaveAgent API   │
│  (Direct Upload)  │             │ (Backend - manages│
│                   │             │  Supabase DB)     │
└───────────────────┘             └─────────┬─────────┘
                                            │
                                            ▼
                                  ┌───────────────────┐
                                  │ Supabase Database │
                                  │   (PostgreSQL)    │
                                  └───────────────────┘
```

## Prerequisites

### Android Dependencies

Add these to your `build.gradle.kts` (Module level):

```kotlin
dependencies {
    // Supabase SDK
    implementation(platform("io.github.jan-tennert.supabase:bom:2.0.0"))
    implementation("io.github.jan-tennert.supabase:storage-kt")
    implementation("io.ktor:ktor-client-android:2.3.0")
    
    // Jetpack components
    implementation("androidx.camera:camera-camera2:1.3.0")
    implementation("androidx.camera:camera-lifecycle:1.3.0")
    implementation("androidx.camera:camera-view:1.3.0")
    implementation("com.google.android.gms:play-services-location:21.0.1")
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("androidx.room:room-runtime:2.6.0")
    implementation("androidx.room:room-ktx:2.6.0")
    kapt("androidx.room:room-compiler:2.6.0")
    
    // Sensor/IMU support
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.5.1")
    
    // Networking
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
}
```

## Configuration

### Supabase Client Setup (Java Implementation)

The Android app uses `SupabaseClient.java` for direct Supabase Storage access and `PaveAgentApiClient.java` for backend API communication.

```java
// SupabaseClient.java - For direct Supabase Storage access
public class SupabaseClient {
    // Supabase Configuration - Updated via MCP integration
    private static final String SUPABASE_URL = "https://avqlakqdqmjfwwpvklep.supabase.co";
    private static final String SUPABASE_KEY = "sb_publishable_F2hK3r0GyCjWzaO51i83sg_3I0CIwmW";
    
    // Legacy anon key (for backward compatibility if needed)
    private static final String SUPABASE_ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...";
    
    // ... storage upload methods
}
```

```java
// PaveAgentApiClient.java - For backend API communication
public class PaveAgentApiClient {
    // Backend API Configuration
    private static final String BACKEND_API_URL = "http://localhost:8001";  // TODO: Update for production
    private static final String API_VERSION = "v1";
    private static final String MOBILE_API_PATH = "/api/" + API_VERSION + "/mobile";
    
    // API Methods:
    // - checkIn(projectId, surveyName, callback)
    // - uploadSurveyData(surveyId, surveyData, callback)
    // - notifyImageUpload(surveyId, filename, storageUrl, lat, lng, heading, callback)
    // - finishSurvey(surveyId, callback)
    // - getSurveyStatus(surveyId, callback)
}
```

### PaveAgent API Client

```kotlin
// PaveAgentApi.kt
interface PaveAgentApi {
    @POST("api/v1/mobile/check-in")
    suspend fun checkIn(@Body request: CheckInRequest): CheckInResponse
    
    @POST("api/v1/mobile/notify-upload")
    suspend fun notifyUpload(@Body request: NotifyUploadRequest): NotifyUploadResponse
    
    @POST("api/v1/mobile/upload-data")
    suspend fun uploadSurveyData(@Body request: MobileSurveyUploadRequest): MobileSurveyUploadResponse
    
    @POST("api/v1/mobile/finish/{surveyId}")
    suspend fun finishSurvey(@Path("surveyId") surveyId: Int): FinishResponse
    
    @GET("api/v1/mobile/survey/{surveyId}/status")
    suspend fun getSurveyStatus(@Path("surveyId") surveyId: Int): SurveyStatusResponse
    
    @GET("api/v1/mobile/surveys")
    suspend fun listSurveys(
        @Query("project_id") projectId: Int? = null,
        @Query("status") status: String? = null
    ): MobileSurveyListResponse
}

// Data classes
data class CheckInRequest(
    val project_id: Int,
    val device_id: String,
    val surveyor_id: String? = null,
    val client_survey_id: String? = null  // For offline sync/idempotency
)

data class CheckInResponse(
    val status: String,
    val survey_id: Int,
    val message: String
)

data class NotifyUploadRequest(
    val survey_id: Int,
    val filename: String,
    val url: String,
    val gps: GpsCoordinates? = null,
    val compass: Float? = null,
    val timestamp: String? = null
)

data class GpsCoordinates(
    val lat: Double,
    val lon: Double
)

// Survey Data Upload Models
data class SurveyInterval(
    val startTime: String,  // ISO format
    val endTime: String,
    val startLatitude: Double,
    val startLongitude: Double,
    val endLatitude: Double,
    val endLongitude: Double,
    val totalDistance: Double,  // km
    val averageSpeed: Double,  // km/h
    val maxSpeed: Double,
    val averageVerticalAcceleration: Double,  // m/s²
    val maxVerticalAcceleration: Double,
    val averageHorizontalAcceleration: Double,
    val maxHorizontalAcceleration: Double,
    val averageIRI: Double,  // m/km
    val maxIRI: Double,
    val gpsPath: List<List<Double>>,  // [[lat, lon], [lat, lon], ...]
    val speeds: List<Double>,
    val verticalAccelerations: List<Double>,
    val iriValues: List<Double>
)

data class MobileSurveyDataPayload(
    val surveyId: String,  // Client-generated ID
    val surveyName: String,
    val startTime: String,  // ISO format
    val endTime: String,
    val duration: Int,  // seconds
    val distance: Double,  // km
    val dataPoints: Int,
    val averageSpeed: Double,  // km/h
    val maxSpeed: Double,
    val averageVerticalAcceleration: Double,  // m/s²
    val averageIRI: Double,  // m/km
    val maxIRI: Double,
    val intervals: List<SurveyInterval>
)

data class MobileSurveyUploadRequest(
    val survey_id: Int,  // Backend survey ID (from check-in)
    val data: MobileSurveyDataPayload? = null,  // Inline data
    val data_url: String? = null  // URL to metadata.json in Supabase (future)
)

data class MobileSurveyUploadResponse(
    val status: String,
    val survey_id: Int,
    val client_survey_id: String?,
    val intervals_count: Int,
    val message: String
)

data class FinishResponse(
    val status: String,
    val survey_id: Int,
    val message: String,
    val pci_score: Double?
)

data class SurveyStatusResponse(
    val survey_id: Int,
    val status: String,
    val image_count: Int,
    val pci_score: Double?,
    val message: String
)

data class MobileSurveyListResponse(
    val surveys: List<MobileSurveySummary>,
    val total: Int
)

data class MobileSurveySummary(
    val id: Int,
    val project_id: Int?,
    val status: String,
    val survey_date: String,
    val pci_score: Double?,
    val image_count: Int,
    val device_id: String?,
    val surveyor_id: String?,
    val client_survey_id: String?,
    val survey_name: String?,
    val average_iri: Double?,
    val max_iri: Double?,
    val average_speed: Double?,
    val distance_km: Double?,
    val duration_seconds: Int?,
    val intervals_count: Int
)
```

## Implementation Guide

### 1. Survey Check-In (with Offline Support)

When starting a new survey session, generate a client-side ID for offline sync:

```kotlin
class SurveyRepository(
    private val api: PaveAgentApi,
    private val supabase: SupabaseClient,
    private val context: Context
) {
    suspend fun startSurvey(projectId: Int, surveyName: String): Result<SurveySession> {
        return try {
            val deviceId = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ANDROID_ID
            )
            
            // Generate client-side survey ID for offline sync
            val clientSurveyId = "survey_${System.currentTimeMillis()}"
            
            val response = api.checkIn(
                CheckInRequest(
                    project_id = projectId,
                    device_id = deviceId,
                    surveyor_id = getCurrentUserId(),
                    client_survey_id = clientSurveyId  // For idempotency
                )
            )
            
            // Store survey session locally
            val session = SurveySession(
                backendSurveyId = response.survey_id,
                clientSurveyId = clientSurveyId,
                projectId = projectId,
                surveyName = surveyName,
                startTime = Instant.now()
            )
            
            saveSurveySession(session)
            Result.success(session)
        } catch (e: Exception) {
            // If offline, create local-only session
            val clientSurveyId = "survey_${System.currentTimeMillis()}"
            val session = SurveySession(
                backendSurveyId = null,  // Will be set when synced
                clientSurveyId = clientSurveyId,
                projectId = projectId,
                surveyName = surveyName,
                startTime = Instant.now()
            )
            saveSurveySession(session)
            Result.success(session)
        }
    }
    
    data class SurveySession(
        val backendSurveyId: Int?,
        val clientSurveyId: String,
        val projectId: Int,
        val surveyName: String,
        val startTime: Instant
    )
}
```

### 2. Sensor Data Collection

Set up accelerometer and GPS tracking for IRI calculation:

```kotlin
class SensorDataCollector(
    private val sensorManager: SensorManager,
    private val locationClient: FusedLocationProviderClient,
    private val context: Context
) {
    private var accelerometerListener: SensorEventListener? = null
    private var gpsListener: LocationCallback? = null
    
    private val verticalAccelerations = mutableListOf<Float>()
    private val horizontalAccelerations = mutableListOf<Float>()
    private val gpsPath = mutableListOf<Location>()
    private val timestamps = mutableListOf<Long>()
    
    private var intervalStartTime: Long = 0
    private val intervals = mutableListOf<SurveyInterval>()
    
    fun startCollecting() {
        // Start accelerometer
        val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        accelerometerListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                    // Vertical acceleration (Z-axis)
                    verticalAccelerations.add(event.values[2])
                    // Horizontal acceleration (X and Y combined)
                    val horizontal = sqrt(
                        event.values[0].toDouble().pow(2) + 
                        event.values[1].toDouble().pow(2)
                    ).toFloat()
                    horizontalAccelerations.add(horizontal)
                    timestamps.add(System.currentTimeMillis())
                }
            }
            
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
        }
        
        sensorManager.registerListener(
            accelerometerListener,
            accelerometer,
            SensorManager.SENSOR_DELAY_FASTEST
        )
        
        // Start GPS tracking
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000)
            .setMinUpdateIntervalMillis(500)
            .build()
        
        gpsListener = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { location ->
                    gpsPath.add(location)
                }
            }
        }
        
        if (ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            locationClient.requestLocationUpdates(
                locationRequest,
                gpsListener as LocationCallback,
                Looper.getMainLooper()
            )
        }
        
        intervalStartTime = System.currentTimeMillis()
    }
    
    fun stopCollecting() {
        accelerometerListener?.let {
            sensorManager.unregisterListener(it)
        }
        gpsListener?.let {
            locationClient.removeLocationUpdates(it)
        }
        
        // Finalize last interval
        finalizeCurrentInterval()
    }
    
    fun finalizeCurrentInterval() {
        if (verticalAccelerations.isEmpty() || gpsPath.isEmpty()) return
        
        val intervalEndTime = System.currentTimeMillis()
        val startLocation = gpsPath.first()
        val endLocation = gpsPath.last()
        
        // Calculate IRI for this interval (simplified - use actual algorithm)
        val iriValues = calculateIRI(verticalAccelerations)
        
        // Calculate distance
        val distance = FloatArray(1)
        Location.distanceBetween(
            startLocation.latitude,
            startLocation.longitude,
            endLocation.latitude,
            endLocation.longitude,
            distance
        )
        val distanceKm = distance[0] / 1000.0
        
        // Calculate speeds
        val speeds = gpsPath.zipWithNext().map { (loc1, loc2) ->
            val dist = FloatArray(1)
            Location.distanceBetween(
                loc1.latitude, loc1.longitude,
                loc2.latitude, loc2.longitude,
                dist
            )
            val timeDiff = (loc2.time - loc1.time) / 1000.0  // seconds
            (dist[0] / 1000.0) / timeDiff * 3600  // km/h
        }
        
        val interval = SurveyInterval(
            startTime = Instant.ofEpochMilli(intervalStartTime).toString(),
            endTime = Instant.ofEpochMilli(intervalEndTime).toString(),
            startLatitude = startLocation.latitude,
            startLongitude = startLocation.longitude,
            endLatitude = endLocation.latitude,
            endLongitude = endLocation.longitude,
            totalDistance = distanceKm,
            averageSpeed = speeds.average(),
            maxSpeed = speeds.maxOrNull() ?: 0.0,
            averageVerticalAcceleration = verticalAccelerations.average().toDouble(),
            maxVerticalAcceleration = verticalAccelerations.maxOrNull()?.toDouble() ?: 0.0,
            averageHorizontalAcceleration = horizontalAccelerations.average().toDouble(),
            maxHorizontalAcceleration = horizontalAccelerations.maxOrNull()?.toDouble() ?: 0.0,
            averageIRI = iriValues.average(),
            maxIRI = iriValues.maxOrNull() ?: 0.0,
            gpsPath = gpsPath.map { listOf(it.latitude, it.longitude) },
            speeds = speeds,
            verticalAccelerations = verticalAccelerations.map { it.toDouble() },
            iriValues = iriValues
        )
        
        intervals.add(interval)
        
        // Clear for next interval
        verticalAccelerations.clear()
        horizontalAccelerations.clear()
        gpsPath.clear()
        timestamps.clear()
        intervalStartTime = intervalEndTime
    }
    
    private fun calculateIRI(accelerations: List<Float>): List<Double> {
        // Simplified IRI calculation - implement actual eIRI algorithm
        // This is a placeholder - use your actual IRI calculation
        return accelerations.map { acc ->
            // Placeholder: convert acceleration to IRI (m/km)
            abs(acc) * 0.5
        }
    }
    
    fun getIntervals(): List<SurveyInterval> = intervals.toList()
    
    fun getTotalDistance(): Double {
        return intervals.sumOf { it.totalDistance }
    }
    
    fun getAverageIRI(): Double {
        return intervals.map { it.averageIRI }.average()
    }
    
    fun getMaxIRI(): Double {
        return intervals.maxOfOrNull { it.maxIRI } ?: 0.0
    }
}
```

### 3. Camera Capture with GPS

Capture images with embedded GPS coordinates:

```kotlin
class CameraViewModel : ViewModel() {
    private val locationClient: FusedLocationProviderClient
    private val sensorManager: SensorManager
    private var currentHeading: Float = 0f
    
    suspend fun captureImage(imageCapture: ImageCapture): CapturedImage? {
        // Get current location
        val location = locationClient.lastLocation.await()
        
        // Capture image
        val outputOptions = ImageCapture.OutputFileOptions.Builder(
            createTempFile()
        ).build()
        
        val result = imageCapture.takePicture(outputOptions, executor).await()
        
        return CapturedImage(
            file = result.savedUri.toFile(),
            gps = GpsCoordinates(
                lat = location.latitude,
                lon = location.longitude
            ),
            compass = currentHeading,
            timestamp = Instant.now().toString()
        )
    }
}
```

### 4. Upload to Supabase Storage

Upload images directly to Supabase (bypasses backend for faster uploads):

```kotlin
class ImageUploader(
    private val supabase: SupabaseClient,
    private val api: PaveAgentApi
) {
    suspend fun uploadImage(
        surveyId: Int,
        image: CapturedImage
    ): Result<String> {
        return try {
            val bucket = supabase.client.storage.from("survey-images")
            val path = "$surveyId/${image.file.name}"
            
            // Upload to Supabase Storage
            bucket.upload(
                path = path,
                data = image.file.readBytes(),
                upsert = false
            )
            
            // Get signed URL (valid for 7 days)
            val url = bucket.createSignedUrl(
                path = path,
                expiresIn = 604800 // 7 days in seconds
            )
            
            // Notify PaveAgent backend
            api.notifyUpload(
                NotifyUploadRequest(
                    survey_id = surveyId,
                    filename = image.file.name,
                    url = url,
                    gps = image.gps,
                    compass = image.compass,
                    timestamp = image.timestamp
                )
            )
            
            Result.success(url)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
```

### 5. Upload Complete Survey Data (IRI/Sensor Data)

Upload survey data with intervals after collection is complete:

```kotlin
class SurveyDataUploader(
    private val api: PaveAgentApi,
    private val collector: SensorDataCollector,
    private val session: SurveySession
) {
    suspend fun uploadSurveyData(): Result<MobileSurveyUploadResponse> {
        return try {
            val intervals = collector.getIntervals()
            
            if (intervals.isEmpty()) {
                return Result.failure(Exception("No sensor data collected"))
            }
            
            // Calculate high-level metrics
            val totalDistance = collector.getTotalDistance()
            val averageIRI = collector.getAverageIRI()
            val maxIRI = collector.getMaxIRI()
            
            val startTime = session.startTime
            val endTime = Instant.now()
            val duration = Duration.between(startTime, endTime).seconds.toInt()
            
            val payload = MobileSurveyDataPayload(
                surveyId = session.clientSurveyId,
                surveyName = session.surveyName,
                startTime = startTime.toString(),
                endTime = endTime.toString(),
                duration = duration,
                distance = totalDistance,
                dataPoints = intervals.sumOf { it.verticalAccelerations.size },
                averageSpeed = intervals.map { it.averageSpeed }.average(),
                maxSpeed = intervals.maxOfOrNull { it.maxSpeed } ?: 0.0,
                averageVerticalAcceleration = intervals.map { it.averageVerticalAcceleration }.average(),
                averageIRI = averageIRI,
                maxIRI = maxIRI,
                intervals = intervals
            )
            
            val backendSurveyId = session.backendSurveyId
                ?: throw Exception("Survey not synced with backend yet")
            
            val response = api.uploadSurveyData(
                MobileSurveyUploadRequest(
                    survey_id = backendSurveyId,
                    data = payload
                )
            )
            
            Result.success(response)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
```

### 6. Offline-First with Room DB

Store images and sensor data locally when offline:

```kotlin
// Entities
@Entity(tableName = "pending_uploads")
data class PendingUpload(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val surveyId: Int?,
    val clientSurveyId: String,
    val filePath: String,
    val latitude: Double,
    val longitude: Double,
    val compass: Float,
    val timestamp: String,
    val status: UploadStatus = UploadStatus.PENDING
)

@Entity(tableName = "survey_sessions")
data class SurveySessionEntity(
    @PrimaryKey val clientSurveyId: String,
    val backendSurveyId: Int?,
    val projectId: Int,
    val surveyName: String,
    val startTime: String,  // ISO format
    val endTime: String?,
    val status: String = "collecting"
)

@Entity(tableName = "survey_intervals")
data class SurveyIntervalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientSurveyId: String,
    val intervalJson: String  // Serialized SurveyInterval
)

enum class UploadStatus {
    PENDING, UPLOADING, COMPLETED, FAILED
}

// DAO
@Dao
interface PendingUploadDao {
    @Query("SELECT * FROM pending_uploads WHERE status = :status")
    fun getByStatus(status: UploadStatus): Flow<List<PendingUpload>>
    
    @Insert
    suspend fun insert(upload: PendingUpload)
    
    @Update
    suspend fun update(upload: PendingUpload)
    
    @Query("DELETE FROM pending_uploads WHERE status = :status")
    suspend fun deleteByStatus(status: UploadStatus)
}

@Dao
interface SurveySessionDao {
    @Query("SELECT * FROM survey_sessions WHERE clientSurveyId = :id")
    suspend fun getByClientId(id: String): SurveySessionEntity?
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: SurveySessionEntity)
    
    @Update
    suspend fun update(session: SurveySessionEntity)
}

@Dao
interface SurveyIntervalDao {
    @Query("SELECT * FROM survey_intervals WHERE clientSurveyId = :clientSurveyId")
    suspend fun getBySurveyId(clientSurveyId: String): List<SurveyIntervalEntity>
    
    @Insert
    suspend fun insert(interval: SurveyIntervalEntity)
    
    @Query("DELETE FROM survey_intervals WHERE clientSurveyId = :clientSurveyId")
    suspend fun deleteBySurveyId(clientSurveyId: String)
}
```

### 7. Background Sync with WorkManager

Sync pending uploads and survey data in the background:

```kotlin
class SyncWorker(
    context: Context,
    params: WorkerParameters,
    private val uploader: ImageUploader,
    private val surveyUploader: SurveyDataUploader,
    private val uploadDao: PendingUploadDao,
    private val sessionDao: SurveySessionDao,
    private val intervalDao: SurveyIntervalDao
) : CoroutineWorker(context, params) {
    
    override suspend fun doWork(): Result {
        // Sync pending image uploads
        val pendingUploads = uploadDao.getByStatus(UploadStatus.PENDING).first()
        
        pendingUploads.forEach { upload ->
            try {
                uploadDao.update(upload.copy(status = UploadStatus.UPLOADING))
                
                val image = CapturedImage(
                    file = File(upload.filePath),
                    gps = GpsCoordinates(upload.latitude, upload.longitude),
                    compass = upload.compass,
                    timestamp = upload.timestamp
                )
                
                val surveyId = upload.surveyId ?: run {
                    // Try to get backend survey ID
                    val session = sessionDao.getByClientId(upload.clientSurveyId)
                    session?.backendSurveyId
                }
                
                if (surveyId != null) {
                    uploader.uploadImage(surveyId, image)
                        .onSuccess {
                            uploadDao.update(upload.copy(status = UploadStatus.COMPLETED))
                        }
                        .onFailure {
                            uploadDao.update(upload.copy(status = UploadStatus.FAILED))
                        }
                }
            } catch (e: Exception) {
                uploadDao.update(upload.copy(status = UploadStatus.FAILED))
            }
        }
        
        // Sync survey data for completed surveys
        val completedSessions = sessionDao.getAllCompleted()
        completedSessions.forEach { session ->
            if (session.backendSurveyId != null) {
                try {
                    val intervals = intervalDao.getBySurveyId(session.clientSurveyId)
                    // Reconstruct payload and upload
                    // ... implementation
                } catch (e: Exception) {
                    // Log error
                }
            }
        }
        
        return Result.success()
    }
}
```

### 8. Finish Survey

When the survey is complete, upload data and trigger processing:

```kotlin
suspend fun finishSurvey(
    session: SurveySession,
    collector: SensorDataCollector
): Result<FinishResponse> {
    return try {
        // Stop sensor collection
        collector.stopCollecting()
        
        // Wait for all pending uploads to complete
        while (uploadDao.getByStatus(UploadStatus.PENDING).first().isNotEmpty() ||
               uploadDao.getByStatus(UploadStatus.UPLOADING).first().isNotEmpty()) {
            delay(1000) // Check every second
        }
        
        // Upload survey data (IRI/sensor data)
        val backendSurveyId = session.backendSurveyId
            ?: return Result.failure(Exception("Survey not synced with backend"))
        
        val uploader = SurveyDataUploader(api, collector, session)
        uploader.uploadSurveyData()
        
        // Trigger processing on backend
        val response = api.finishSurvey(backendSurveyId)
        Result.success(response)
    } catch (e: Exception) {
        Result.failure(e)
    }
}
```

## UI Example (Jetpack Compose)

```kotlin
@Composable
fun SurveyScreen(
    viewModel: SurveyViewModel = hiltViewModel()
) {
    val surveyState by viewModel.surveyState.collectAsState()
    val pendingCount by viewModel.pendingUploadCount.collectAsState()
    val isCollectingData by viewModel.isCollectingSensorData.collectAsState()
    val currentIRI by viewModel.currentIRI.collectAsState()
    val distanceKm by viewModel.distanceKm.collectAsState()
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // Survey info card
        Card {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Survey #${surveyState.surveyId}", style = MaterialTheme.typography.headlineSmall)
                Text("Images: ${surveyState.imageCount}")
                Text("Pending uploads: $pendingCount")
                Text("Status: ${surveyState.status}")
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Divider()
                
                Spacer(modifier = Modifier.height(8.dp))
                
                // Sensor data metrics
                Text("Sensor Data:", style = MaterialTheme.typography.titleMedium)
                Text("Distance: ${String.format("%.2f", distanceKm)} km")
                Text("Current IRI: ${String.format("%.2f", currentIRI)} m/km")
                Text("Collecting: ${if (isCollectingData) "Yes" else "No"}")
            }
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        // Camera preview
        CameraPreview(
            onImageCaptured = { image ->
                viewModel.captureImage(image)
            }
        )
        
        Spacer(modifier = Modifier.height(16.dp))
        
        // Action buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Button(
                onClick = { viewModel.startSensorCollection() },
                enabled = surveyState.isActive && !isCollectingData
            ) {
                Text("Start Survey")
            }
            
            Button(
                onClick = { viewModel.captureImage() },
                enabled = surveyState.isActive && isCollectingData
            ) {
                Text("Capture")
            }
            
            Button(
                onClick = { viewModel.finishSurvey() },
                enabled = surveyState.isActive && pendingCount == 0
            ) {
                Text("Finish Survey")
            }
        }
    }
}
```

## Security Considerations

1. **API Keys**: Store `SUPABASE_PUBLISHABLE_KEY` in `local.properties` or use BuildConfig. NEVER include the Secret Key in the mobile app.
2. **HTTPS Only**: All API calls must use HTTPS
3. **Token Refresh**: Implement token refresh if using authentication
4. **Image Validation**: Validate image format and size before upload
5. **Sensor Permissions**: Request location and sensor permissions at runtime

## Troubleshooting

### Common Issues

1. **Upload fails with 413**: Image too large. Compress before upload.
2. **Network timeout**: Increase Retrofit timeout or use chunked upload.
3. **GPS not available**: Handle LocationSettingsException and prompt user.
4. **Storage permission denied**: Request WRITE_EXTERNAL_STORAGE on API < 29.
5. **Sensor data not collecting**: Check sensor availability and permissions.
6. **IRI calculation errors**: Verify accelerometer calibration and sampling rate.

### Debug Logging

```kotlin
// Enable Supabase logging
val client = createSupabaseClient(...) {
    defaultLogLevel = LogLevel.DEBUG
}

// Enable Retrofit logging
val okHttpClient = OkHttpClient.Builder()
    .addInterceptor(HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    })
    .build()
```

## Testing

### Mock API for Development

```kotlin
class MockPaveAgentApi : PaveAgentApi {
    private var surveyCounter = 1
    
    override suspend fun checkIn(request: CheckInRequest): CheckInResponse {
        return CheckInResponse(
            status = "success",
            survey_id = surveyCounter++,
            message = "Mock survey created"
        )
    }
    
    override suspend fun notifyUpload(request: NotifyUploadRequest): NotifyUploadResponse {
        return NotifyUploadResponse(
            status = "success",
            survey_id = request.survey_id,
            image_count = 1,
            message = "Mock upload recorded"
        )
    }
    
    override suspend fun uploadSurveyData(request: MobileSurveyUploadRequest): MobileSurveyUploadResponse {
        return MobileSurveyUploadResponse(
            status = "success",
            survey_id = request.survey_id,
            client_survey_id = request.data?.surveyId,
            intervals_count = request.data?.intervals?.size ?: 0,
            message = "Mock data uploaded"
        )
    }
    
    // ... other methods
}
```

## API Reference

For complete API documentation, see:
- Backend API: `http://localhost:8001/docs` (FastAPI Swagger)
- Supabase Storage: https://supabase.com/docs/guides/storage

### Supabase Database Schema

The following tables are available in the Supabase database:

#### `survey` table
| Column | Type | Description |
|--------|------|-------------|
| id | INTEGER | Primary key |
| survey_date | TIMESTAMP | Survey timestamp |
| pci_score | DOUBLE | Pavement Condition Index score |
| area_scanned | DOUBLE | Area scanned in survey |
| status | VARCHAR | Survey status (pending, processing, completed) |
| project_id | INTEGER | Foreign key to project table |
| device_id | VARCHAR | Mobile device identifier |
| surveyor_id | VARCHAR | Surveyor/user identifier |
| client_survey_id | VARCHAR | Client-generated ID for offline sync |
| survey_name | VARCHAR | Human-readable survey name |
| average_iri | DOUBLE | Average IRI (m/km) |
| max_iri | DOUBLE | Maximum IRI (m/km) |
| average_speed | DOUBLE | Average speed (km/h) |
| max_speed | DOUBLE | Maximum speed (km/h) |
| distance_km | DOUBLE | Total distance (km) |
| duration_seconds | INTEGER | Survey duration |
| intervals_count | INTEGER | Number of measurement intervals |
| start_latitude | DOUBLE | Starting GPS latitude |
| start_longitude | DOUBLE | Starting GPS longitude |
| end_latitude | DOUBLE | Ending GPS latitude |
| end_longitude | DOUBLE | Ending GPS longitude |
| gps_path | JSONB | Array of GPS coordinates |
| sensor_data | JSONB | Additional sensor metadata |
| speeds | JSONB | Speed measurements array |
| vertical_accelerations | JSONB | Vertical acceleration array |
| horizontal_accelerations | JSONB | Horizontal acceleration array |

#### `survey_images` table
| Column | Type | Description |
|--------|------|-------------|
| id | INTEGER | Primary key |
| survey_id | INTEGER | Foreign key to survey |
| filename | VARCHAR | Image filename |
| storage_url | TEXT | Supabase Storage URL |
| latitude | DOUBLE | GPS latitude at capture |
| longitude | DOUBLE | GPS longitude at capture |
| compass_heading | DOUBLE | Compass heading at capture |
| captured_at | TIMESTAMP | Capture timestamp |
| uploaded_at | TIMESTAMP | Upload timestamp |
| metadata | JSONB | Additional metadata |

#### `survey_intervals` table
| Column | Type | Description |
|--------|------|-------------|
| id | INTEGER | Primary key |
| survey_id | INTEGER | Foreign key to survey |
| interval_index | INTEGER | Interval sequence number |
| start_time | TIMESTAMP | Interval start time |
| end_time | TIMESTAMP | Interval end time |
| distance_km | DOUBLE | Distance in interval |
| average_iri | DOUBLE | Average IRI in interval |
| max_iri | DOUBLE | Maximum IRI in interval |
| gps_path | JSONB | GPS coordinates in interval |
| iri_values | JSONB | IRI measurements array |

## Complete Workflow Example

```kotlin
class SurveyViewModel(
    private val repository: SurveyRepository,
    private val collector: SensorDataCollector,
    private val imageUploader: ImageUploader
) : ViewModel() {
    
    suspend fun startSurvey(projectId: Int, surveyName: String) {
        repository.startSurvey(projectId, surveyName)
            .onSuccess { session ->
                collector.startCollecting()
                _isCollectingData.value = true
            }
    }
    
    suspend fun captureImage() {
        cameraViewModel.captureImage()
            .onSuccess { image ->
                val session = getCurrentSession()
                imageUploader.uploadImage(session.backendSurveyId!!, image)
            }
    }
    
    suspend fun finishSurvey() {
        val session = getCurrentSession()
        collector.stopCollecting()
        
        // Upload sensor data
        val uploader = SurveyDataUploader(api, collector, session)
        uploader.uploadSurveyData()
        
        // Finish on backend
        repository.finishSurvey(session, collector)
        
        _isCollectingData.value = false
    }
}
```

This updated guide now includes complete sensor data collection, IRI measurement, and the new `/upload-data` endpoint for uploading complete survey data with intervals.
