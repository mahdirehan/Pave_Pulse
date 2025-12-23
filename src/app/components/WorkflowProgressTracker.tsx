import React from 'react';
import { Box, Typography, Stack } from '@mui/material';
import { CheckCircle, Circle } from '@mui/icons-material';

export type WorkflowStep = 'mount' | 'calibrate' | 'setup' | 'record' | 'upload';

interface WorkflowProgressTrackerProps {
  currentStep: WorkflowStep;
  completedSteps: WorkflowStep[];
}

const steps: { id: WorkflowStep; label: string }[] = [
  { id: 'mount', label: 'Mount' },
  { id: 'calibrate', label: 'Calibrate' },
  { id: 'setup', label: 'Setup' },
  { id: 'record', label: 'Record' },
  { id: 'upload', label: 'Upload' }
];

export function WorkflowProgressTracker({ currentStep, completedSteps }: WorkflowProgressTrackerProps) {
  const getStepState = (stepId: WorkflowStep): 'completed' | 'current' | 'upcoming' => {
    if (completedSteps.includes(stepId)) return 'completed';
    if (stepId === currentStep) return 'current';
    return 'upcoming';
  };

  return (
    <Box
      sx={{
        width: '100%',
        padding: 'var(--spacing-2)',
        backgroundColor: 'var(--card)',
        borderBottom: '1px solid var(--border)'
      }}
    >
      <Stack direction="row" justifyContent="space-between" alignItems="center" sx={{ position: 'relative' }}>
        {/* Progress Line */}
        <Box
          sx={{
            position: 'absolute',
            top: '12px',
            left: '10%',
            right: '10%',
            height: '2px',
            backgroundColor: 'var(--border)',
            zIndex: 0
          }}
        />
        <Box
          sx={{
            position: 'absolute',
            top: '12px',
            left: '10%',
            width: `${((steps.findIndex(s => s.id === currentStep) + completedSteps.length * 0.2) / (steps.length - 1)) * 80}%`,
            height: '2px',
            backgroundColor: 'var(--primary)',
            zIndex: 0,
            transition: 'width 0.3s ease'
          }}
        />

        {steps.map((step, index) => {
          const state = getStepState(step.id);
          return (
            <Box
              key={step.id}
              sx={{
                display: 'flex',
                flexDirection: 'column',
                alignItems: 'center',
                flex: 1,
                zIndex: 1
              }}
            >
              {/* Step Circle */}
              <Box
                sx={{
                  width: 28,
                  height: 28,
                  borderRadius: '50%',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  backgroundColor:
                    state === 'completed'
                      ? 'var(--action-ok)'
                      : state === 'current'
                      ? 'var(--primary)'
                      : 'var(--muted)',
                  border: state === 'current' ? '3px solid var(--primary)' : 'none',
                  transition: 'all 0.3s ease',
                  mb: 1
                }}
              >
                {state === 'completed' ? (
                  <CheckCircle sx={{ fontSize: 18, color: 'white' }} />
                ) : state === 'current' ? (
                  <Box
                    sx={{
                      width: 10,
                      height: 10,
                      borderRadius: '50%',
                      backgroundColor: 'white',
                      animation: 'pulse 1.5s ease-in-out infinite'
                    }}
                  />
                ) : (
                  <Circle sx={{ fontSize: 12, color: 'var(--muted-foreground)' }} />
                )}
              </Box>

              {/* Step Label */}
              <Typography
                variant="caption"
                sx={{
                  fontSize: '0.7rem',
                  fontWeight: state === 'current' ? 600 : 400,
                  color:
                    state === 'completed'
                      ? 'var(--action-ok)'
                      : state === 'current'
                      ? 'var(--primary)'
                      : 'var(--muted-foreground)',
                  textAlign: 'center'
                }}
              >
                {step.label}
              </Typography>
            </Box>
          );
        })}
      </Stack>

      <style>
        {`
          @keyframes pulse {
            0%, 100% { transform: scale(1); opacity: 1; }
            50% { transform: scale(1.3); opacity: 0.7; }
          }
        `}
      </style>
    </Box>
  );
}
