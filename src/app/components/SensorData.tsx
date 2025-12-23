import React, { useEffect, useState } from 'react';
import { Box, Paper, Typography, Stack, Chip, Alert } from '@mui/material';
import { LocationOn, Speed, TrendingUp } from '@mui/icons-material';

export interface SensorDataType {
  latitude: number | null;
  longitude: number | null;
  accuracy: number | null;
  speed: number | null;
  accelerationX: number;
  accelerationY: number;
  accelerationZ: number;
  timestamp: number;
}

interface SensorDataProps {
  onDataUpdate?: (data: SensorDataType) => void;
}

export function SensorData({ onDataUpdate }: SensorDataProps) {
  const [sensorData, setSensorData] = useState<SensorDataType>({
    latitude: null,
    longitude: null,
    accuracy: null,
    speed: null,
    accelerationX: 0,
    accelerationY: 0,
    accelerationZ: 0,
    timestamp: Date.now()
  });

  const [gpsStatus, setGpsStatus] = useState<'searching' | 'active' | 'error'>('searching');
  const [gpsErrorMessage, setGpsErrorMessage] = useState<string>('');

  useEffect(() => {
    // Get GPS location
    let watchId: number | undefined;
    
    if ('geolocation' in navigator) {
      // First try to get current position to test permissions
      navigator.geolocation.getCurrentPosition(
        (position) => {
          // Success - now set up continuous watching
          const updateData = {
            ...sensorData,
            latitude: position.coords.latitude,
            longitude: position.coords.longitude,
            accuracy: position.coords.accuracy,
            speed: position.coords.speed,
            timestamp: Date.now()
          };
          setSensorData(prev => ({ ...prev, ...updateData }));
          setGpsStatus('active');
          setGpsErrorMessage('');
          onDataUpdate?.(updateData);
          
          // Start watching position
          watchId = navigator.geolocation.watchPosition(
            (pos) => {
              const newData = {
                ...sensorData,
                latitude: pos.coords.latitude,
                longitude: pos.coords.longitude,
                accuracy: pos.coords.accuracy,
                speed: pos.coords.speed,
                timestamp: Date.now()
              };
              setSensorData(prev => ({ ...prev, ...newData }));
              setGpsStatus('active');
              onDataUpdate?.(newData);
            },
            (error) => {
              handleGpsError(error);
            },
            {
              enableHighAccuracy: true,
              maximumAge: 10000,
              timeout: 15000
            }
          );
        },
        (error) => {
          handleGpsError(error);
        },
        {
          enableHighAccuracy: true,
          timeout: 10000,
          maximumAge: 0
        }
      );
    } else {
      setGpsStatus('error');
      setGpsErrorMessage('Geolocation is not supported by this browser');
    }

    const handleGpsError = (error: GeolocationPositionError) => {
      setGpsStatus('error');
      switch (error.code) {
        case error.PERMISSION_DENIED:
          setGpsErrorMessage('Location permission denied. Please enable location access in your browser settings.');
          break;
        case error.POSITION_UNAVAILABLE:
          setGpsErrorMessage('Location information unavailable. Please check your device settings.');
          break;
        case error.TIMEOUT:
          setGpsErrorMessage('Location request timed out. Trying again...');
          // Retry after timeout
          setTimeout(() => {
            setGpsStatus('searching');
          }, 2000);
          break;
        default:
          setGpsErrorMessage('An unknown error occurred while getting location.');
      }
    };

    // Get accelerometer data
    let lastUpdate = Date.now();
    
    const handleMotion = (event: DeviceMotionEvent) => {
      const now = Date.now();
      if (now - lastUpdate > 100) { // Throttle to 10 updates per second
        lastUpdate = now;
        setSensorData(prev => ({
          ...prev,
          accelerationX: event.accelerationIncludingGravity?.x || 0,
          accelerationY: event.accelerationIncludingGravity?.y || 0,
          accelerationZ: event.accelerationIncludingGravity?.z || 0,
          timestamp: now
        }));
      }
    };

    // Request permission for iOS 13+
    if (typeof (DeviceMotionEvent as any).requestPermission === 'function') {
      (DeviceMotionEvent as any).requestPermission()
        .then((permissionState: string) => {
          if (permissionState === 'granted') {
            window.addEventListener('devicemotion', handleMotion);
          }
        })
        .catch(console.error);
    } else {
      window.addEventListener('devicemotion', handleMotion);
    }

    return () => {
      if (watchId !== undefined) {
        navigator.geolocation.clearWatch(watchId);
      }
      window.removeEventListener('devicemotion', handleMotion);
    };
  }, []);

  const getGpsStatusColor = () => {
    switch (gpsStatus) {
      case 'active': return 'success';
      case 'searching': return 'warning';
      case 'error': return 'error';
    }
  };

  const getGpsStatusText = () => {
    switch (gpsStatus) {
      case 'active': return 'GPS Active';
      case 'searching': return 'Searching...';
      case 'error': return 'GPS Error';
    }
  };

  return (
    <Paper 
      elevation={2} 
      sx={{ 
        p: 2, 
        backgroundColor: 'var(--card)',
        borderRadius: 'var(--radius-lg)'
      }}
    >
      <Stack spacing={2}>
        {/* GPS Status */}
        <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
          <Typography variant="subtitle1" sx={{ color: 'var(--card-foreground)' }}>
            Location Data
          </Typography>
          <Chip
            label={getGpsStatusText()}
            color={getGpsStatusColor()}
            size="small"
            icon={<LocationOn />}
          />
        </Box>

        {/* GPS Error Message */}
        {gpsStatus === 'error' && gpsErrorMessage && (
          <Alert severity="error" sx={{ fontSize: '0.875rem' }}>
            {gpsErrorMessage}
          </Alert>
        )}

        {/* GPS Coordinates */}
        <Stack spacing={1}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
            <LocationOn sx={{ color: 'var(--primary)', fontSize: 20 }} />
            <Typography variant="body2" sx={{ color: 'var(--muted-foreground)' }}>
              Lat: {sensorData.latitude?.toFixed(6) || 'N/A'}
            </Typography>
          </Box>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
            <LocationOn sx={{ color: 'var(--primary)', fontSize: 20 }} />
            <Typography variant="body2" sx={{ color: 'var(--muted-foreground)' }}>
              Lng: {sensorData.longitude?.toFixed(6) || 'N/A'}
            </Typography>
          </Box>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
            <Speed sx={{ color: 'var(--accent)', fontSize: 20 }} />
            <Typography variant="body2" sx={{ color: 'var(--muted-foreground)' }}>
              Accuracy: {sensorData.accuracy?.toFixed(2) || 'N/A'} m
            </Typography>
          </Box>
        </Stack>

        {/* Acceleration Data */}
        <Box sx={{ mt: 2 }}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, mb: 1 }}>
            <TrendingUp sx={{ color: 'var(--primary)', fontSize: 20 }} />
            <Typography variant="subtitle2" sx={{ color: 'var(--card-foreground)' }}>
              Acceleration
            </Typography>
          </Box>
          <Stack spacing={0.5}>
            <Typography variant="body2" sx={{ color: 'var(--muted-foreground)' }}>
              X: {sensorData.accelerationX.toFixed(2)} m/s²
            </Typography>
            <Typography variant="body2" sx={{ color: 'var(--muted-foreground)' }}>
              Y: {sensorData.accelerationY.toFixed(2)} m/s²
            </Typography>
            <Typography variant="body2" sx={{ color: 'var(--muted-foreground)' }}>
              Z: {sensorData.accelerationZ.toFixed(2)} m/s²
            </Typography>
          </Stack>
        </Box>
      </Stack>
    </Paper>
  );
}