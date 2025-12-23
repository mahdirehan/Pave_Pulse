import React from 'react';
import { Box, Typography, Paper, Stack, Button } from '@mui/material';
import { Close, CheckCircle } from '@mui/icons-material';

interface DeviceMountGuideProps {
  onDismiss: () => void;
}

export function DeviceMountGuide({ onDismiss }: DeviceMountGuideProps) {
  const steps = [
    {
      title: '1. Mount Suction Cup',
      description: 'Attach the suction cup mount to your windshield at eye level'
    },
    {
      title: '2. Position Phone',
      description: 'Place phone horizontally in landscape mode facing the road'
    },
    {
      title: '3. Secure & Cover',
      description: 'Lock phone in mount and attach anti-glare cloth if needed'
    }
  ];

  return (
    <Box
      sx={{
        position: 'fixed',
        top: 0,
        left: 0,
        right: 0,
        bottom: 0,
        backgroundColor: 'rgba(0, 0, 0, 0.8)',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        zIndex: 9998,
        padding: 'var(--spacing-2)'
      }}
    >
      <Paper
        elevation={8}
        sx={{
          maxWidth: '500px',
          width: '100%',
          padding: 'var(--spacing-3)',
          position: 'relative'
        }}
      >
        <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', mb: 3 }}>
          <Typography variant="h6" sx={{ color: 'var(--foreground)', fontWeight: 600 }}>
            Device Mounting Guide
          </Typography>
          <Button
            size="small"
            onClick={onDismiss}
            sx={{ minWidth: 'auto', color: 'var(--muted-foreground)' }}
          >
            <Close />
          </Button>
        </Box>

        <Stack spacing={3}>
          {steps.map((step, index) => (
            <Box
              key={index}
              sx={{
                display: 'flex',
                gap: 2,
                p: 2,
                backgroundColor: 'var(--muted)',
                borderRadius: '8px',
                borderLeft: '4px solid var(--primary)'
              }}
            >
              <Box
                sx={{
                  minWidth: 40,
                  height: 40,
                  borderRadius: '50%',
                  backgroundColor: 'var(--primary)',
                  color: 'white',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  fontWeight: 700
                }}
              >
                {index + 1}
              </Box>
              <Box sx={{ flex: 1 }}>
                <Typography variant="subtitle2" sx={{ mb: 0.5, fontWeight: 600 }}>
                  {step.title}
                </Typography>
                <Typography variant="body2" sx={{ color: 'var(--muted-foreground)', fontSize: '0.85rem' }}>
                  {step.description}
                </Typography>
              </Box>
            </Box>
          ))}
        </Stack>

        <Box sx={{ mt: 3, p: 2, backgroundColor: 'rgba(56, 142, 60, 0.1)', borderRadius: '8px' }}>
          <Box sx={{ display: 'flex', alignItems: 'center', gap: 1, mb: 1 }}>
            <CheckCircle sx={{ color: 'var(--action-ok)', fontSize: 20 }} />
            <Typography variant="subtitle2" sx={{ fontWeight: 600, color: 'var(--action-ok)' }}>
              Safety Tip
            </Typography>
          </Box>
          <Typography variant="caption" sx={{ color: 'var(--foreground)' }}>
            Ensure the mount is secure and does not obstruct your view before driving.
          </Typography>
        </Box>

        <Button
          fullWidth
          variant="contained"
          size="large"
          onClick={onDismiss}
          sx={{
            mt: 3,
            backgroundColor: 'var(--primary)',
            '&:hover': {
              backgroundColor: 'var(--dark-mint)'
            }
          }}
        >
          Got It
        </Button>
      </Paper>
    </Box>
  );
}
