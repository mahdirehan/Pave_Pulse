import React, { useEffect } from 'react';
import { Snackbar, Alert } from '@mui/material';
import { VolumeUp } from '@mui/icons-material';

interface VoicePromptProps {
  message: string;
  open: boolean;
  onClose: () => void;
  autoHideDuration?: number;
  speakMessage?: boolean;
}

export function VoicePrompt({
  message,
  open,
  onClose,
  autoHideDuration = 4000,
  speakMessage = false
}: VoicePromptProps) {
  useEffect(() => {
    if (open && speakMessage && 'speechSynthesis' in window) {
      const utterance = new SpeechSynthesisUtterance(message);
      utterance.rate = 0.9;
      utterance.pitch = 1;
      utterance.volume = 0.8;
      window.speechSynthesis.speak(utterance);
    }
  }, [open, message, speakMessage]);

  return (
    <Snackbar
      open={open}
      autoHideDuration={autoHideDuration}
      onClose={onClose}
      anchorOrigin={{ vertical: 'top', horizontal: 'center' }}
      sx={{ top: '80px !important' }}
    >
      <Alert
        onClose={onClose}
        severity="info"
        icon={<VolumeUp />}
        sx={{
          width: '100%',
          backgroundColor: 'var(--primary)',
          color: 'white',
          fontSize: '0.95rem',
          fontWeight: 500,
          '& .MuiAlert-icon': {
            color: 'white'
          }
        }}
      >
        {message}
      </Alert>
    </Snackbar>
  );
}
