import React, { useState } from 'react';
import { 
  Box, 
  Typography, 
  TextField, 
  Button, 
  Paper,
  FormHelperText
} from '@mui/material';
import logo from 'figma:asset/1565693a466ca5f42179493dc4185427e2f68bda.png';

interface OnboardingScreenProps {
  onComplete: (imei: string) => void;
}

export function OnboardingScreen({ onComplete }: OnboardingScreenProps) {
  const [imei, setImei] = useState('');
  const [error, setError] = useState('');

  const handleSubmit = () => {
    if (!imei || imei.length < 15) {
      setError('Please enter a valid 15-digit IMEI number');
      return;
    }
    onComplete(imei);
  };

  return (
    <Box
      sx={{
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'center',
        minHeight: '100vh',
        backgroundColor: 'var(--background)',
        padding: 'var(--spacing-2)'
      }}
    >
      <Paper
        elevation={2}
        sx={{
          padding: 'var(--spacing-4)',
          maxWidth: '400px',
          width: '100%',
          textAlign: 'center'
        }}
      >
        <Box sx={{ mb: 3 }}>
          <img 
            src={logo} 
            alt="Paveagent Logo" 
            style={{ 
              height: '80px', 
              width: '80px',
              objectFit: 'contain',
              margin: '0 auto'
            }} 
          />
        </Box>
        
        <Typography variant="h5" sx={{ mb: 1, color: 'var(--foreground)' }}>
          Welcome to Paveagent
        </Typography>
        
        <Typography 
          variant="body2" 
          sx={{ 
            mb: 4, 
            color: 'var(--muted-foreground)' 
          }}
        >
          Enter your device IMEI to get started
        </Typography>

        <TextField
          fullWidth
          label="IMEI Number"
          variant="outlined"
          value={imei}
          onChange={(e) => {
            setImei(e.target.value.replace(/\D/g, ''));
            setError('');
          }}
          error={!!error}
          helperText={error || 'Find IMEI in Settings > About'}
          inputProps={{ maxLength: 15 }}
          sx={{ mb: 3 }}
        />

        <Button
          fullWidth
          variant="contained"
          size="large"
          onClick={handleSubmit}
          sx={{
            backgroundColor: 'var(--primary)',
            '&:hover': {
              backgroundColor: 'var(--dark-mint)'
            }
          }}
        >
          Continue
        </Button>
      </Paper>
    </Box>
  );
}
