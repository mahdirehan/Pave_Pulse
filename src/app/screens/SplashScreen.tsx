import React from 'react';
import { Box, Typography } from '@mui/material';
import logo from 'figma:asset/1565693a466ca5f42179493dc4185427e2f68bda.png';

interface SplashScreenProps {
  onComplete: () => void;
}

export function SplashScreen({ onComplete }: SplashScreenProps) {
  React.useEffect(() => {
    const timer = setTimeout(() => {
      onComplete();
    }, 2000);
    
    return () => clearTimeout(timer);
  }, [onComplete]);

  return (
    <Box
      sx={{
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'center',
        minHeight: '100vh',
        backgroundColor: 'var(--primary)',
        gap: 3
      }}
    >
      <img 
        src={logo} 
        alt="Paveagent Logo" 
        style={{ 
          height: '120px', 
          width: '120px',
          objectFit: 'contain'
        }} 
      />
      <Typography 
        variant="h4" 
        sx={{ 
          color: 'white',
          fontWeight: 600
        }}
      >
        Paveagent
      </Typography>
      <Typography 
        variant="body2" 
        sx={{ 
          color: 'rgba(255, 255, 255, 0.8)',
          position: 'absolute',
          bottom: 40
        }}
      >
        Version 1.0.0
      </Typography>
    </Box>
  );
}
