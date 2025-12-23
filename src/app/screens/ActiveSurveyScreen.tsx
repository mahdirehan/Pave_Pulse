import React, { useState, useEffect } from 'react';
import { Box, Typography, Button, Stack, Fade } from '@mui/material';
import { Stop, CameraAlt } from '@mui/icons-material';
import { PersistentStatusBar } from '../components/PersistentStatusBar';
import { OrientationLock } from '../components/OrientationLock';

interface ActiveSurveyScreenProps {
  mode: string;
  onStop: (data: SurveyData) => void;
  voiceFeedbackEnabled?: boolean;
}

export interface SurveyData {
  duration: number;
  distance: number;
  avgSpeed: number;
  avgIRI: number;
  maxIRI: number;
  dataPoints: number;
}

export function ActiveSurveyScreen({ mode, onStop, voiceFeedbackEnabled = false }: ActiveSurveyScreenProps) {
  const [duration, setDuration] = useState(0);
  const [distance, setDistance] = useState(0);
  const [speed, setSpeed] = useState(0);
  const [iri, setIri] = useState(0);
  const [maxIRI, setMaxIRI] = useState(0);
  const [dataPoints, setDataPoints] = useState(0);
  const [iriSum, setIriSum] = useState(0);
  const [gpsSignal, setGpsSignal] = useState<0 | 1 | 2 | 3 | 4 | 5>(0);
  const [batteryLevel, setBatteryLevel] = useState(100);
  const [showUI, setShowUI] = useState(true);
  const [isDriving, setIsDriving] = useState(false);
  const [photoFlash, setPhotoFlash] = useState(false);

  useEffect(() => {
    // Duration timer
    const timer = setInterval(() => {
      setDuration((prev) => prev + 1);
    }, 1000);

    // GPS tracking for speed and distance
    let watchId: number | undefined;
    let lastPosition: GeolocationPosition | null = null;

    if ('geolocation' in navigator) {
      watchId = navigator.geolocation.watchPosition(
        (position) => {
          const currentSpeed = position.coords.speed || 0;
          setSpeed(currentSpeed * 3.6); // Convert m/s to km/h
          
          // Update GPS signal based on accuracy
          const accuracy = position.coords.accuracy;
          if (accuracy < 10) setGpsSignal(5);
          else if (accuracy < 20) setGpsSignal(4);
          else if (accuracy < 50) setGpsSignal(3);
          else if (accuracy < 100) setGpsSignal(2);
          else setGpsSignal(1);

          // Check if driving (speed > 5 km/h)
          if (currentSpeed * 3.6 > 5) {
            setIsDriving(true);
          } else {
            setIsDriving(false);
          }

          if (lastPosition) {
            const dist = calculateDistance(
              lastPosition.coords.latitude,
              lastPosition.coords.longitude,
              position.coords.latitude,
              position.coords.longitude
            );
            setDistance((prev) => prev + dist);
          }
          lastPosition = position;
        },
        () => setGpsSignal(0),
        { enableHighAccuracy: true, maximumAge: 1000 }
      );
    }

    // Battery status
    if ('getBattery' in navigator) {
      (navigator as any).getBattery().then((battery: any) => {
        setBatteryLevel(Math.round(battery.level * 100));
        battery.addEventListener('levelchange', () => {
          setBatteryLevel(Math.round(battery.level * 100));
        });
      });
    }

    // Simulate IRI calculation from accelerometer
    const handleMotion = (event: DeviceMotionEvent) => {
      const acc = event.accelerationIncludingGravity;
      if (acc) {
        // Simplified IRI calculation based on vertical acceleration variance
        const verticalAcc = Math.abs(acc.z || 0);
        const simulatedIRI = Math.max(0, Math.min(10, verticalAcc / 2));
        
        setIri(simulatedIRI);
        setMaxIRI((prev) => Math.max(prev, simulatedIRI));
        setIriSum((prev) => prev + simulatedIRI);
        setDataPoints((prev) => prev + 1);
      }
    };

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

    // Auto-hide UI after 3 seconds when driving
    let hideTimer: NodeJS.Timeout;
    const handleUserInteraction = () => {
      setShowUI(true);
      clearTimeout(hideTimer);
      if (isDriving) {
        hideTimer = setTimeout(() => {
          setShowUI(false);
        }, 3000);
      }
    };

    window.addEventListener('touchstart', handleUserInteraction);
    window.addEventListener('click', handleUserInteraction);

    return () => {
      clearInterval(timer);
      if (watchId !== undefined) {
        navigator.geolocation.clearWatch(watchId);
      }
      window.removeEventListener('devicemotion', handleMotion);
      window.removeEventListener('touchstart', handleUserInteraction);
      window.removeEventListener('click', handleUserInteraction);
      clearTimeout(hideTimer);
    };
  }, [isDriving]);

  const calculateDistance = (lat1: number, lon1: number, lat2: number, lon2: number) => {
    const R = 6371e3; // Earth's radius in meters
    const φ1 = (lat1 * Math.PI) / 180;
    const φ2 = (lat2 * Math.PI) / 180;
    const Δφ = ((lat2 - lat1) * Math.PI) / 180;
    const Δλ = ((lon2 - lon1) * Math.PI) / 180;

    const a =
      Math.sin(Δφ / 2) * Math.sin(Δφ / 2) +
      Math.cos(φ1) * Math.cos(φ2) * Math.sin(Δλ / 2) * Math.sin(Δλ / 2);
    const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));

    return R * c; // Distance in meters
  };

  const getIRIColor = (iriValue: number) => {
    if (iriValue < 2.0) return 'var(--iri-good)';
    if (iriValue < 4.0) return 'var(--iri-fair)';
    if (iriValue < 6.0) return 'var(--iri-poor)';
    return 'var(--iri-very-poor)';
  };

  const getIRIStatus = (iriValue: number) => {
    if (iriValue < 2.0) return 'Good';
    if (iriValue < 4.0) return 'Fair';
    if (iriValue < 6.0) return 'Poor';
    return 'Very Poor';
  };

  const formatDuration = (seconds: number) => {
    const mins = Math.floor(seconds / 60);
    const secs = seconds % 60;
    return `${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}`;
  };

  const handleStop = () => {
    onStop({
      duration,
      distance,
      avgSpeed: distance > 0 ? (distance / (duration || 1)) * 3.6 : 0,
      avgIRI: dataPoints > 0 ? iriSum / dataPoints : 0,
      maxIRI,
      dataPoints
    });
  };

  return (
    <Box
      sx={{
        display: 'flex',
        flexDirection: 'column',
        minHeight: '100vh',
        backgroundColor: '#000000',
        color: 'white',
        padding: 0,
        position: 'relative'
      }}
    >
      {/* Orientation Lock Check */}
      <OrientationLock requiredOrientation="landscape" showPrompt />
      
      {/* Persistent Status Bar */}
      <PersistentStatusBar
        gpsSignal={gpsSignal}
        isRecording={true}
        batteryLevel={batteryLevel}
        voiceFeedbackEnabled={voiceFeedbackEnabled}
      />

      {/* Photo Flash Indicator */}
      {photoFlash && (
        <Box
          sx={{
            position: 'absolute',
            top: '50%',
            left: '50%',
            transform: 'translate(-50%, -50%)',
            zIndex: 9999
          }}
        >
          <CameraAlt
            sx={{
              fontSize: 80,
              color: 'white',
              animation: 'flash 0.3s ease-out',
              filter: 'drop-shadow(0 0 20px white)'
            }}
          />
        </Box>
      )}

      {/* Main Content - Only shown when showUI is true or not driving */}
      <Fade in={showUI || !isDriving} timeout={300}>
        <Box sx={{ flex: 1 }}>
          {/* Top Stats Bar */}
          <Box
            sx={{
              backgroundColor: 'rgba(0, 0, 0, 0.7)',
              padding: 'var(--spacing-2)',
              borderBottom: '1px solid rgba(255, 255, 255, 0.1)'
            }}
          >
            <Stack direction="row" justifyContent="space-around" spacing={2}>
              <Box sx={{ textAlign: 'center' }}>
                <Typography variant="caption" sx={{ opacity: 0.7, fontSize: '0.75rem' }}>
                  SPEED
                </Typography>
                <Typography variant="h6" sx={{ fontWeight: 700 }}>
                  {speed.toFixed(0)} km/h
                </Typography>
              </Box>
              <Box sx={{ textAlign: 'center' }}>
                <Typography variant="caption" sx={{ opacity: 0.7, fontSize: '0.75rem' }}>
                  DISTANCE
                </Typography>
                <Typography variant="h6" sx={{ fontWeight: 700 }}>
                  {distance.toFixed(0)} m
                </Typography>
              </Box>
              <Box sx={{ textAlign: 'center' }}>
                <Typography variant="caption" sx={{ opacity: 0.7, fontSize: '0.75rem' }}>
                  TIME
                </Typography>
                <Typography variant="h6" sx={{ fontWeight: 700 }}>
                  {formatDuration(duration)}
                </Typography>
              </Box>
            </Stack>
          </Box>

          {/* Center - Live IRI Display */}
          <Box
            sx={{
              flex: 1,
              display: 'flex',
              flexDirection: 'column',
              alignItems: 'center',
              justifyContent: 'center',
              padding: 'var(--spacing-4)',
              minHeight: '300px'
            }}
          >
            <Typography 
              variant="caption" 
              sx={{ 
                opacity: 0.7, 
                mb: 2,
                fontSize: '1rem',
                letterSpacing: '0.1em'
              }}
            >
              CURRENT IRI
            </Typography>
            <Box
              sx={{
                padding: 'var(--spacing-3)',
                borderRadius: '16px',
                backgroundColor: getIRIColor(iri),
                boxShadow: `0 0 40px ${getIRIColor(iri)}`
              }}
            >
              <Typography
                sx={{
                  fontSize: '4rem',
                  fontWeight: 700,
                  lineHeight: 1,
                  color: 'white'
                }}
              >
                {iri.toFixed(1)}
              </Typography>
            </Box>
            <Typography
              variant="h6"
              sx={{
                color: 'white',
                opacity: 0.9,
                fontWeight: 600,
                mt: 2
              }}
            >
              {getIRIStatus(iri)}
            </Typography>
            
            <Box sx={{ mt: 4, textAlign: 'center' }}>
              <Typography variant="caption" sx={{ opacity: 0.5, fontSize: '0.75rem' }}>
                MAX IRI: {maxIRI.toFixed(1)} • DATA POINTS: {dataPoints}
              </Typography>
            </Box>
          </Box>
        </Box>
      </Fade>

      {/* Bottom - Stop Button (Always visible in Driver Mode) */}
      <Box
        sx={{
          padding: 'var(--spacing-3)',
          backgroundColor: 'rgba(0, 0, 0, 0.9)',
          borderTop: '1px solid rgba(255, 255, 255, 0.1)'
        }}
      >
        <Button
          fullWidth
          variant="contained"
          size="large"
          startIcon={<Stop />}
          onClick={handleStop}
          sx={{
            backgroundColor: 'var(--action-rec)',
            color: 'white',
            padding: 'var(--spacing-2)',
            fontSize: '1.2rem',
            fontWeight: 700,
            borderRadius: '12px',
            animation: isDriving ? 'none' : 'pulse 2s ease-in-out infinite',
            '&:hover': {
              backgroundColor: '#B71C1C'
            }
          }}
        >
          STOP RECORDING
        </Button>
        
        <Typography 
          variant="caption" 
          sx={{ 
            display: 'block',
            textAlign: 'center',
            mt: 2,
            opacity: 0.5
          }}
        >
          Recording {mode.toUpperCase()}
        </Typography>
      </Box>

      <style>
        {`
          @keyframes flash {
            0% { opacity: 0; transform: scale(0.5); }
            50% { opacity: 1; transform: scale(1.2); }
            100% { opacity: 0; transform: scale(1); }
          }
          @keyframes pulse {
            0%, 100% { box-shadow: 0 0 0 0 rgba(211, 47, 47, 0.7); }
            50% { box-shadow: 0 0 0 15px rgba(211, 47, 47, 0); }
          }
        `}
      </style>
    </Box>
  );
}