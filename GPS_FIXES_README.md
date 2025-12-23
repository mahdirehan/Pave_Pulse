# GPS and Sensor Data Collection Fixes

## Issues Fixed

The following GPS and sensor data collection issues have been resolved:

### 1. **Location Callback Not Created** ✅
- **Problem**: The `createLocationCallback()` method existed but wasn't being called during initialization
- **Fix**: Added `createLocationCallback()` call in `initializeManagers()` method
- **Impact**: GPS location updates are now properly received

### 2. **GPS Provider Validation** ✅
- **Problem**: No validation of GPS provider availability
- **Fix**: Added checks for both GPS and Network providers in `startLocationUpdates()`
- **Impact**: Better error handling when GPS is disabled

### 3. **GPS Data Quality Monitoring** ✅
- **Problem**: No validation of GPS data quality
- **Fix**: Added accuracy checking in `onLocationChanged()` method
- **Impact**: Warnings when GPS accuracy is poor (>50 meters)

### 4. **GPS Initialization on Survey Start** ✅
- **Problem**: GPS not properly restarted when new survey begins
- **Fix**: Enhanced `startNewSurvey()` to force GPS restart
- **Impact**: Fresh GPS data collection for each survey

### 5. **Speed Calculation Issues** ✅
- **Problem**: Speed showed non-zero values when device was stationary
- **Fix**: Added stationary detection with thresholds (GPS speed < 0.5 m/s, distance < 1m)
- **Impact**: Speed is now 0 when stationary, accurate when moving

### 6. **Distance Units** ✅
- **Problem**: Distance was calculated in meters instead of kilometers
- **Fix**: Converted distance calculation from meters to kilometers
- **Impact**: Distance now shows in kilometers as expected

### 7. **Acceleration Data Collection** ✅
- **Problem**: Accelerometer data wasn't being stored properly
- **Fix**: Enhanced sensor registration and data storage in `startNewSurvey()`
- **Impact**: Acceleration data now properly collected and stored

### 8. **Unrealistic Speed Readings** ✅
- **Problem**: Speed showed unrealistic values like 30 km/h for walking
- **Fix**: Added robust speed validation and filtering
- **Impact**: Speed readings now realistic and accurate

### 9. **Data Quality Validation** ✅
- **Problem**: No validation of data quality and realism
- **Fix**: Added comprehensive data validation and quality checks
- **Impact**: All readings now validated for realism and accuracy

### 10. **Better User Feedback** ✅
- **Problem**: No user feedback about GPS and sensor status
- **Fix**: Added comprehensive status checks and user notifications
- **Impact**: Users know when GPS and sensors are working or need attention

## New Features Added

### 1. **GPS Status Check Menu**
- Access via: Menu → "Check GPS Status"
- Shows GPS provider status and permissions

### 2. **GPS Test Functionality**
- Access via: Menu → "Test GPS Functionality"
- Comprehensive GPS diagnostic with detailed results

### 3. **GPS Restart Function**
- Access via: Menu → "Restart GPS"
- Forces GPS restart with better error handling

### 4. **Acceleration Test Functionality**
- Access via: Menu → "Test Acceleration Data"
- Comprehensive accelerometer diagnostic with detailed results

### 5. **Data Quality Validation**
- Access via: Menu → "Validate Data Quality"
- Comprehensive data quality assessment and validation

## Data Accuracy Improvements

### **Speed Calculation:**
- **Stationary Detection**: Speed = 0 when GPS speed < 0.1 m/s or movement < 2m
- **Realistic Validation**: GPS speed > 20 m/s (>72 km/h) marked as invalid
- **Calculated Speed Validation**: Calculated speed > 25 km/h marked as invalid
- **GPS Speed Priority**: Uses GPS speed when available, falls back to calculated speed
- **Accurate Units**: All speeds in km/h

### **Distance Calculation:**
- **Proper Units**: Distance now calculated in kilometers (not meters)
- **Segment Validation**: Distance segments > 1km ignored as likely GPS errors
- **Accurate Measurement**: Sum of all valid GPS point-to-point distances
- **Precise Calculation**: Uses Android's `distanceTo()` method for accuracy

### **Acceleration Data:**
- **Proper Storage**: Accelerometer data now stored in Survey object
- **Realistic Validation**: Acceleration > 20 m/s² capped at 20 m/s²
- **Noise Filtering**: Values < 0.01 m/s² set to 0
- **Sensor Registration**: Ensures sensors are active during surveys
- **Data Validation**: Checks sensor availability and recording status

### **Data Quality Validation:**
- **Comprehensive Checks**: Validates all data types for realism
- **Quality Reports**: Provides detailed quality assessment
- **Warning System**: Alerts users to potentially unrealistic readings
- **Real-time Monitoring**: Continuous validation during data collection

## Troubleshooting Steps

### If GPS coordinates are still showing as 0:

1. **Check GPS Permissions**
   - Go to Settings → Apps → ViaNova Android → Permissions
   - Ensure "Location" permission is granted

2. **Enable GPS**
   - Go to Settings → Location
   - Turn on "Location" and "GPS"

3. **Test GPS Functionality**
   - Open the app
   - Go to Menu → "Test GPS Functionality"
   - Check the results

4. **Go Outdoors**
   - GPS signal is weak indoors
   - Move to an open outdoor area
   - Wait 30-60 seconds for GPS signal

5. **Restart GPS**
   - Go to Menu → "Restart GPS"
   - Wait for confirmation message

### If speed shows unrealistic values:

1. **Check Speed Validation**
   - The app now validates all speed readings for realism
   - Unrealistic speeds (>25 km/h for walking) are filtered out
   - Use "Validate Data Quality" to check current readings

2. **Test Speed Accuracy**
   - Move around and check if speed changes realistically
   - Speed should be 0 when stationary, 1-6 km/h when walking

### If acceleration data is missing:

1. **Test Acceleration Data**
   - Go to Menu → "Test Acceleration Data"
   - Check sensor status and data collection

2. **Ensure Survey is Active**
   - Acceleration data only collected during active surveys
   - Start a new survey to begin data collection

3. **Check Sensor Permissions**
   - Ensure app has sensor access permissions

### If data quality issues persist:

1. **Validate Data Quality**
   - Go to Menu → "Validate Data Quality"
   - Check the comprehensive quality report
   - Look for warnings about unrealistic readings

2. **Check GPS Signal**
   - Poor GPS signal can cause data quality issues
   - Move to open outdoor area for better signal

### Common Issues:

- **"No GPS signal detected"**: Go outdoors and wait for signal
- **"GPS is disabled"**: Enable GPS in device settings
- **"Location permission required"**: Grant location permission in app settings
- **"Poor GPS accuracy"**: Move to open area away from buildings
- **"No acceleration data"**: Start a survey and move the device
- **"Unrealistic speed detected"**: GPS error filtered out automatically
- **"High acceleration detected"**: Sensor error filtered out automatically

## Technical Details

### GPS Data Collection Flow:
1. App starts → Location callback created
2. Survey starts → GPS and sensors restarted with fresh data
3. Location updates received → Data stored in `locationPoints` list
4. Speed calculated with validation → Stored in Survey object
5. Acceleration data processed with validation → Stored in Survey object
6. Distance calculated with validation → Stored in Survey object
7. Survey ends → All validated data saved to metadata.json

### Key Methods Modified:
- `initializeManagers()`: Creates location callback
- `startLocationUpdates()`: Enhanced GPS provider validation
- `onLocationChanged()`: Added GPS quality monitoring, stationary detection, and speed validation
- `startNewSurvey()`: Forces GPS and sensor restart for fresh data
- `calculateAndSetSurveyStatistics()`: Converts distance to kilometers with validation
- `handleAccelerometerReading()`: Enhanced data storage, validation, and debugging
- `validateDataQuality()`: Comprehensive data quality assessment

### Data Validation Rules:
- **Speed**: GPS speed > 20 m/s or calculated speed > 25 km/h marked as invalid
- **Distance**: Segments > 1km ignored as likely GPS errors
- **Acceleration**: Values > 20 m/s² capped at 20 m/s²
- **Stationary Detection**: Movement < 2m or GPS speed < 0.1 m/s considered stationary

### Data Storage:
- GPS coordinates stored in `locationPoints` ArrayList
- Speed data calculated with validation and stored in Survey object
- Distance calculated in kilometers from valid GPS point distances
- Acceleration data stored in Survey object arrays with validation
- All data validated and saved to metadata.json when survey ends

## Testing

To verify all fixes work:

1. Start a new survey
2. Stay stationary for 10 seconds (speed should be 0)
3. Walk around outdoors for 1-2 minutes
4. Check that speed changes realistically (0-6 km/h for walking)
5. End the survey
6. Use "Validate Data Quality" to check all readings
7. Check the metadata.json file
8. Verify:
   - GPS coordinates are not 0
   - Distance is in kilometers and realistic
   - Speed is 0 when stationary, realistic when moving
   - Acceleration arrays contain validated data
   - No unrealistic readings (warnings in quality report)

All data should now be properly collected, validated, and accurately stored in your survey metadata files. 