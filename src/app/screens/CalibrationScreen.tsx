import React, { useState, useEffect } from 'react';
import {
  Box,
  Typography,
  Button,
  Paper,
  Stack,
  LinearProgress,
  Alert,
  Slider
} from '@mui/material';
import { CheckCircle } from '@mui/icons-material';
import { WorkflowProgressTracker, WorkflowStep } from '../components/WorkflowProgressTracker';
import { OrientationLock } from '../components/OrientationLock';

interface CalibrationScreenProps {
  onComplete: () => void;
  onCancel: () => void;
}

export function CalibrationScreen({ onComplete, onCancel }: CalibrationScreenProps) {
  const [acceleration, setAcceleration] = useState({ x: 0, y: 0, z: 0 });
  const [isCalibrated, setIsCalibrated] = useState(false);

  useEffect(() => {
    const handleMotion = (event: DeviceMotionEvent) => {
      const acc = {
        x: event.accelerationIncludingGravity?.x || 0,
        y: event.accelerationIncludingGravity?.y || 0,
        z: event.accelerationIncludingGravity?.z || 0
      };
      setAcceleration(acc);
      
      // Check if device is level (all values close to 0, except Z which should be ~9.8)
      const isLevel = Math.abs(acc.x) < 1 && Math.abs(acc.y) < 1;
      setIsCalibrated(isLevel);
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
      window.removeEventListener('devicemotion', handleMotion);
    };
  }, []);

  const getValueColor = (value: number) => {
    const abs = Math.abs(value);
    if (abs < 1) return 'var(--action-ok)';
    if (abs < 2) return 'var(--action-fit)';
    return 'var(--action-rec)';
  };

  const normalizeValue = (value: number) => {
    // Map -10 to 10 range to 0-100 for slider display
    return ((value + 10) / 20) * 100;
  };

  return (
    <Box
      sx={{
        display: 'flex',
        flexDirection: 'column',
        minHeight: '100vh',
        backgroundColor: 'var(--background)'
      }}
    >
      <WorkflowProgressTracker currentStep="calibrate" completedSteps={['mount']} />
      
      <Box sx={{ padding: 'var(--spacing-2)' }}>
        <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', mb: 2, mt: 2 }}>
          <Typography variant="h5" sx={{ color: 'var(--foreground)', fontWeight: 600 }}>
            Device Calibration
          </Typography>
          <OrientationLock requiredOrientation="portrait" />
        </Box>

        <Alert severity="info" sx={{ mb: 3 }}>
          Mount your phone flat and stable. Adjust until all values are in the green zone.
        </Alert>

        {/* Device Illustration */}
        <Paper
          elevation={2}
          sx={{
            padding: 'var(--spacing-3)',
            mb: 3,
            textAlign: 'center',
            backgroundColor: 'var(--muted)'
          }}
        >
          <Box
            sx={{
              width: '120px',
              height: '180px',
              margin: '0 auto',
              border: '4px solid var(--foreground)',
              borderRadius: '12px',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              backgroundColor: 'var(--card)',
              position: 'relative',
              transform: `rotateX(${acceleration.y * 5}deg) rotateY(${acceleration.x * 5}deg)`,
              transition: 'transform 0.1s ease'
            }}
          >
            <Typography variant="caption" sx={{ color: 'var(--muted-foreground)' }}>
              Phone
            </Typography>
            {isCalibrated && (
              <CheckCircle
                sx={{
                  position: 'absolute',
                  top: '50%',
                  left: '50%',
                  transform: 'translate(-50%, -50%)',
                  fontSize: 40,
                  color: 'var(--action-ok)'
                }}
              />
            )}
          </Box>
        </Paper>

        <Paper
          elevation={2}
          sx={{
            padding: 'var(--spacing-3)',
            mb: 3
          }}
        >
          <Stack spacing={3}>
            {/* X Axis */}
            <Box>
              <Box sx={{ display: 'flex', justifyContent: 'space-between', mb: 1 }}>
                <Typography variant="body2" sx={{ color: 'var(--muted-foreground)', fontWeight: 600 }}>
                  X-Axis (Left/Right)
                </Typography>
                <Typography 
                  variant="h6" 
                  sx={{ 
                    color: getValueColor(acceleration.x),
                    fontWeight: 700,
                    fontSize: '1.1rem'
                  }}
                >
                  {acceleration.x.toFixed(2)}
                </Typography>
              </Box>
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                <Typography variant="caption" sx={{ fontSize: '0.65rem' }}>-10</Typography>
                <Slider
                  value={normalizeValue(acceleration.x)}
                  disabled
                  sx={{
                    flex: 1,
                    '& .MuiSlider-thumb': {
                      backgroundColor: getValueColor(acceleration.x),
                      width: 16,
                      height: 16
                    },
                    '& .MuiSlider-track': {
                      backgroundColor: getValueColor(acceleration.x),
                      border: 'none'
                    },
                    '& .MuiSlider-rail': {
                      backgroundColor: 'var(--muted)',
                      opacity: 1
                    }
                  }}
                />
                <Typography variant="caption" sx={{ fontSize: '0.65rem' }}>+10</Typography>
              </Box>
            </Box>

            {/* Y Axis */}
            <Box>
              <Box sx={{ display: 'flex', justifyContent: 'space-between', mb: 1 }}>
                <Typography variant="body2" sx={{ color: 'var(--muted-foreground)', fontWeight: 600 }}>
                  Y-Axis (Forward/Back)
                </Typography>
                <Typography 
                  variant="h6" 
                  sx={{ 
                    color: getValueColor(acceleration.y),
                    fontWeight: 700,
                    fontSize: '1.1rem'
                  }}
                >
                  {acceleration.y.toFixed(2)}
                </Typography>
              </Box>
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 1 }}>
                <Typography variant="caption" sx={{ fontSize: '0.65rem' }}>-10</Typography>
                <Slider
                  value={normalizeValue(acceleration.y)}
                  disabled
                  sx={{
                    flex: 1,
                    '& .MuiSlider-thumb': {
                      backgroundColor: getValueColor(acceleration.y),
                      width: 16,
                      height: 16
                    },
                    '& .MuiSlider-track': {
                      backgroundColor: getValueColor(acceleration.y),
                      border: 'none'
                    },
                    '& .MuiSlider-rail': {
                      backgroundColor: 'var(--muted)',
                      opacity: 1
                    }
                  }}
                />
                <Typography variant="caption" sx={{ fontSize: '0.65rem' }}>+10</Typography>
              </Box>
            </Box>

            {/* Z Axis */}
            <Box>
              <Box sx={{ display: 'flex', justifyContent: 'space-between', mb: 1 }}>
                <Typography variant="body2" sx={{ color: 'var(--muted-foreground)', fontWeight: 600 }}>
                  Z-Axis (Vertical)
                </Typography>
                <Typography 
                  variant="h6" 
                  sx={{ 
                    color: 'var(--foreground)',
                    fontWeight: 700,
                    fontSize: '1.1rem'
                  }}
                >
                  {acceleration.z.toFixed(2)}
                </Typography>
              </Box>
            </Box>

            {isCalibrated && (
              <Alert 
                severity="success" 
                icon={<CheckCircle />}
                sx={{ mt: 2 }}
              >
                Device is level and ready!
              </Alert>
            )}
          </Stack>
        </Paper>

        <Stack direction="row" spacing={2}>
          <Button
            fullWidth
            variant="outlined"
            onClick={onCancel}
            sx={{
              borderColor: 'var(--border)',
              color: 'var(--foreground)'
            }}
          >
            Cancel
          </Button>
          <Button
            fullWidth
            variant="contained"
            disabled={!isCalibrated}
            onClick={onComplete}
            sx={{
              backgroundColor: 'var(--action-ok)',
              '&:hover': {
                backgroundColor: '#2E7D32'
              },
              '&:disabled': {
                backgroundColor: 'var(--muted)'
              }
            }}
          >
            Next
          </Button>
        </Stack>
      </Box>
    </Box>
  );
}