import React, { useState, useEffect } from 'react';
import { Box, Typography, Paper } from '@mui/material';
import { ScreenRotation, LockOpen, Lock } from '@mui/icons-material';

type OrientationState = 'portrait' | 'landscape-locked' | 'landscape-free';

interface OrientationLockProps {
  requiredOrientation?: 'landscape' | 'portrait';
  showPrompt?: boolean;
}

export function OrientationLock({ requiredOrientation = 'landscape', showPrompt = false }: OrientationLockProps) {
  const [orientation, setOrientation] = useState<OrientationState>('portrait');
  const [isCorrect, setIsCorrect] = useState(false);

  useEffect(() => {
    const checkOrientation = () => {
      const isLandscape = window.innerWidth > window.innerHeight;
      setIsCorrect(
        (requiredOrientation === 'landscape' && isLandscape) ||
        (requiredOrientation === 'portrait' && !isLandscape)
      );
      
      if (isLandscape) {
        setOrientation('landscape-locked');
      } else {
        setOrientation('portrait');
      }
    };

    checkOrientation();
    window.addEventListener('resize', checkOrientation);
    window.addEventListener('orientationchange', checkOrientation);

    return () => {
      window.removeEventListener('resize', checkOrientation);
      window.removeEventListener('orientationchange', checkOrientation);
    };
  }, [requiredOrientation]);

  // Full-screen rotation prompt
  if (!isCorrect && showPrompt) {
    return (
      <Box
        sx={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: '#000000',
          display: 'flex',
          flexDirection: 'column',
          alignItems: 'center',
          justifyContent: 'center',
          zIndex: 9999,
          color: 'white'
        }}
      >
        <ScreenRotation sx={{ fontSize: 80, mb: 3, animation: 'spin 2s linear infinite' }} />
        <Typography variant="h5" sx={{ mb: 2, textAlign: 'center' }}>
          {requiredOrientation === 'landscape' ? 'Rotate Device to Landscape' : 'Rotate Device to Portrait'}
        </Typography>
        <Typography variant="body2" sx={{ opacity: 0.7, textAlign: 'center' }}>
          For optimal survey recording, please rotate your device
        </Typography>
        <style>
          {`
            @keyframes spin {
              0% { transform: rotate(0deg); }
              100% { transform: rotate(90deg); }
            }
          `}
        </style>
      </Box>
    );
  }

  // Persistent status bar
  return (
    <Paper
      elevation={0}
      sx={{
        display: 'flex',
        alignItems: 'center',
        gap: 1,
        padding: '4px 12px',
        backgroundColor: isCorrect ? 'rgba(56, 142, 60, 0.1)' : 'rgba(158, 158, 158, 0.1)',
        borderRadius: '20px',
        border: isCorrect ? '1px solid var(--action-ok)' : '1px solid #9E9E9E'
      }}
    >
      {isCorrect ? (
        <Lock sx={{ fontSize: 16, color: 'var(--action-ok)' }} />
      ) : (
        <LockOpen sx={{ fontSize: 16, color: '#9E9E9E' }} />
      )}
      <Typography variant="caption" sx={{ fontSize: '0.7rem', color: isCorrect ? 'var(--action-ok)' : '#9E9E9E' }}>
        {orientation === 'landscape-locked' ? 'Landscape' : 'Portrait'}
      </Typography>
    </Paper>
  );
}
