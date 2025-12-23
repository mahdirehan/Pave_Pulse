import React from 'react';
import { Box, Typography, Stack } from '@mui/material';
import { SignalCellular4Bar, SignalCellular3Bar, SignalCellular2Bar, SignalCellular1Bar, SignalCellularConnectedNoInternet0Bar, FiberManualRecord, Battery20, Battery50, Battery80, BatteryFull, Mic, MicOff } from '@mui/icons-material';

interface PersistentStatusBarProps {
  gpsSignal: 0 | 1 | 2 | 3 | 4 | 5; // 0 = no signal, 5 = excellent
  isRecording: boolean;
  batteryLevel: number; // 0-100
  voiceFeedbackEnabled: boolean;
}

export function PersistentStatusBar({
  gpsSignal,
  isRecording,
  batteryLevel,
  voiceFeedbackEnabled
}: PersistentStatusBarProps) {
  const getGPSIcon = () => {
    const color = gpsSignal === 0 ? '#EF5350' : gpsSignal <= 2 ? '#FFA726' : '#4CAF50';
    
    switch (gpsSignal) {
      case 0:
        return <SignalCellularConnectedNoInternet0Bar sx={{ fontSize: 18, color }} />;
      case 1:
        return <SignalCellular1Bar sx={{ fontSize: 18, color }} />;
      case 2:
        return <SignalCellular2Bar sx={{ fontSize: 18, color }} />;
      case 3:
        return <SignalCellular3Bar sx={{ fontSize: 18, color }} />;
      case 4:
      case 5:
        return <SignalCellular4Bar sx={{ fontSize: 18, color }} />;
      default:
        return <SignalCellularConnectedNoInternet0Bar sx={{ fontSize: 18, color: '#EF5350' }} />;
    }
  };

  const getBatteryIcon = () => {
    const color = batteryLevel < 15 ? '#EF5350' : batteryLevel < 30 ? '#FFA726' : '#4CAF50';
    
    if (batteryLevel < 20) {
      return <Battery20 sx={{ fontSize: 18, color }} />;
    } else if (batteryLevel < 50) {
      return <Battery50 sx={{ fontSize: 18, color }} />;
    } else if (batteryLevel < 80) {
      return <Battery80 sx={{ fontSize: 18, color }} />;
    } else {
      return <BatteryFull sx={{ fontSize: 18, color }} />;
    }
  };

  return (
    <Box
      sx={{
        width: '100%',
        backgroundColor: 'rgba(0, 0, 0, 0.85)',
        padding: '6px 16px',
        borderBottom: '1px solid rgba(255, 255, 255, 0.1)'
      }}
    >
      <Stack direction="row" justifyContent="space-between" alignItems="center">
        {/* GPS Signal */}
        <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
          {getGPSIcon()}
          <Typography variant="caption" sx={{ fontSize: '0.7rem', color: 'white' }}>
            GPS
          </Typography>
        </Box>

        {/* Recording Indicator */}
        {isRecording && (
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
            <FiberManualRecord
              sx={{
                fontSize: 12,
                color: '#EF5350',
                animation: 'blink 1s ease-in-out infinite'
              }}
            />
            <Typography variant="caption" sx={{ fontSize: '0.7rem', color: 'white', fontWeight: 600 }}>
              REC
            </Typography>
          </Box>
        )}

        {/* Voice Feedback */}
        {voiceFeedbackEnabled && (
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 0.5 }}>
            <Mic sx={{ fontSize: 16, color: 'white' }} />
          </Box>
        )}

        {/* Battery Level */}
        <Box
          sx={{
            display: 'flex',
            alignItems: 'center',
            gap: 0.5,
            padding: '2px 8px',
            borderRadius: '12px',
            backgroundColor: batteryLevel < 15 ? 'rgba(239, 83, 80, 0.2)' : 'transparent'
          }}
        >
          {getBatteryIcon()}
          <Typography
            variant="caption"
            sx={{
              fontSize: '0.7rem',
              color: batteryLevel < 15 ? '#EF5350' : 'white',
              fontWeight: batteryLevel < 15 ? 600 : 400
            }}
          >
            {batteryLevel}%
          </Typography>
        </Box>
      </Stack>

      <style>
        {`
          @keyframes blink {
            0%, 100% { opacity: 1; }
            50% { opacity: 0.3; }
          }
        `}
      </style>
    </Box>
  );
}
