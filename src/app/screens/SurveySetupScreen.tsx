import React, { useState } from 'react';
import {
  Box,
  Typography,
  Button,
  Paper,
  Stack,
  TextField,
  ToggleButtonGroup,
  ToggleButton,
  Chip
} from '@mui/material';
import {
  ShowChart,
  CameraAlt,
  Videocam,
  CheckCircle
} from '@mui/icons-material';

export type SurveyMode = 'iri' | 'iri-photo' | 'iri-video';

interface SurveySetupScreenProps {
  onStartSurvey: (mode: SurveyMode, name?: string) => void;
  onCalibrate: () => void;
  isCalibrated: boolean;
}

export function SurveySetupScreen({ onStartSurvey, onCalibrate, isCalibrated }: SurveySetupScreenProps) {
  const [mode, setMode] = useState<SurveyMode>('iri');
  const [surveyName, setSurveyName] = useState('');

  const handleStartSurvey = () => {
    if (!isCalibrated) {
      onCalibrate();
      return;
    }
    onStartSurvey(mode, surveyName || undefined);
  };

  return (
    <Box
      sx={{
        display: 'flex',
        flexDirection: 'column',
        minHeight: '100vh',
        backgroundColor: 'var(--background)',
        padding: 'var(--spacing-2)'
      }}
    >
      <Typography 
        variant="h5" 
        sx={{ 
          mb: 3, 
          mt: 2,
          color: 'var(--foreground)',
          fontWeight: 600
        }}
      >
        Start Survey
      </Typography>

      <Stack spacing={3}>
        {/* Survey Name */}
        <Paper elevation={2} sx={{ p: 'var(--spacing-2)' }}>
          <Typography variant="subtitle2" sx={{ mb: 2, color: 'var(--foreground)' }}>
            Survey Name (Optional)
          </Typography>
          <TextField
            fullWidth
            placeholder="e.g., Main Street Survey"
            value={surveyName}
            onChange={(e) => setSurveyName(e.target.value)}
            variant="outlined"
            size="small"
          />
        </Paper>

        {/* Survey Mode Selection */}
        <Paper elevation={2} sx={{ p: 'var(--spacing-2)' }}>
          <Typography variant="subtitle2" sx={{ mb: 2, color: 'var(--foreground)' }}>
            Survey Mode
          </Typography>
          
          <Stack spacing={2}>
            <Button
              fullWidth
              variant={mode === 'iri' ? 'contained' : 'outlined'}
              onClick={() => setMode('iri')}
              startIcon={<ShowChart />}
              sx={{
                justifyContent: 'flex-start',
                padding: 'var(--spacing-1-5)',
                backgroundColor: mode === 'iri' ? 'var(--primary)' : 'transparent',
                borderColor: 'var(--border)',
                color: mode === 'iri' ? 'white' : 'var(--foreground)',
                '&:hover': {
                  backgroundColor: mode === 'iri' ? 'var(--dark-mint)' : 'rgba(110, 196, 184, 0.1)'
                }
              }}
            >
              <Box sx={{ textAlign: 'left', flex: 1 }}>
                <Typography variant="body1">IRI Only</Typography>
                <Typography variant="caption" sx={{ opacity: 0.7 }}>
                  Record road roughness data
                </Typography>
              </Box>
            </Button>

            <Button
              fullWidth
              variant={mode === 'iri-photo' ? 'contained' : 'outlined'}
              onClick={() => setMode('iri-photo')}
              startIcon={<CameraAlt />}
              sx={{
                justifyContent: 'flex-start',
                padding: 'var(--spacing-1-5)',
                backgroundColor: mode === 'iri-photo' ? 'var(--primary)' : 'transparent',
                borderColor: 'var(--border)',
                color: mode === 'iri-photo' ? 'white' : 'var(--foreground)',
                '&:hover': {
                  backgroundColor: mode === 'iri-photo' ? 'var(--dark-mint)' : 'rgba(110, 196, 184, 0.1)'
                }
              }}
            >
              <Box sx={{ textAlign: 'left', flex: 1 }}>
                <Typography variant="body1">IRI + Photos</Typography>
                <Typography variant="caption" sx={{ opacity: 0.7 }}>
                  Capture photos at intervals
                </Typography>
              </Box>
            </Button>

            <Button
              fullWidth
              variant={mode === 'iri-video' ? 'contained' : 'outlined'}
              onClick={() => setMode('iri-video')}
              startIcon={<Videocam />}
              sx={{
                justifyContent: 'flex-start',
                padding: 'var(--spacing-1-5)',
                backgroundColor: mode === 'iri-video' ? 'var(--primary)' : 'transparent',
                borderColor: 'var(--border)',
                color: mode === 'iri-video' ? 'white' : 'var(--foreground)',
                '&:hover': {
                  backgroundColor: mode === 'iri-video' ? 'var(--dark-mint)' : 'rgba(110, 196, 184, 0.1)'
                }
              }}
            >
              <Box sx={{ textAlign: 'left', flex: 1 }}>
                <Typography variant="body1">IRI + Video</Typography>
                <Typography variant="caption" sx={{ opacity: 0.7 }}>
                  Continuous video recording
                </Typography>
              </Box>
            </Button>
          </Stack>
        </Paper>

        {/* Calibration Status */}
        <Paper 
          elevation={2} 
          sx={{ 
            p: 'var(--spacing-2)',
            borderLeft: isCalibrated ? '4px solid var(--action-ok)' : '4px solid var(--action-fit)'
          }}
        >
          <Box sx={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
            <Box>
              <Typography variant="subtitle2" sx={{ color: 'var(--foreground)' }}>
                Device Calibration
              </Typography>
              <Typography variant="caption" sx={{ color: 'var(--muted-foreground)' }}>
                {isCalibrated ? 'Device is calibrated and ready' : 'Calibration required before recording'}
              </Typography>
            </Box>
            {isCalibrated ? (
              <CheckCircle sx={{ color: 'var(--action-ok)', fontSize: 32 }} />
            ) : (
              <Chip 
                label="Required" 
                size="small"
                sx={{ 
                  backgroundColor: 'var(--action-fit)',
                  color: 'white'
                }}
              />
            )}
          </Box>
        </Paper>

        {/* Action Buttons */}
        <Stack spacing={2} sx={{ mt: 'auto', pt: 3 }}>
          {!isCalibrated && (
            <Button
              fullWidth
              variant="contained"
              size="large"
              onClick={onCalibrate}
              sx={{
                backgroundColor: 'var(--action-fit)',
                color: 'white',
                padding: 'var(--spacing-1-5)',
                '&:hover': {
                  backgroundColor: '#F9A825'
                }
              }}
            >
              Calibrate Device
            </Button>
          )}
          
          <Button
            fullWidth
            variant="contained"
            size="large"
            onClick={handleStartSurvey}
            disabled={!isCalibrated}
            sx={{
              backgroundColor: 'var(--action-rec)',
              color: 'white',
              padding: 'var(--spacing-2)',
              fontSize: '1.1rem',
              '&:hover': {
                backgroundColor: '#B71C1C'
              },
              '&:disabled': {
                backgroundColor: 'var(--muted)',
                color: 'var(--muted-foreground)'
              }
            }}
          >
            {isCalibrated ? 'START RECORDING' : 'CALIBRATE TO START'}
          </Button>
        </Stack>
      </Stack>
    </Box>
  );
}
