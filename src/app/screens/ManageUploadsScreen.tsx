import React from 'react';
import {
  Box,
  Typography,
  Paper,
  Stack,
  Button,
  IconButton,
  Chip,
  Divider
} from '@mui/material';
import {
  CloudUpload,
  Delete,
  Refresh,
  Visibility,
  CheckCircle,
  Error,
  Schedule
} from '@mui/icons-material';

export interface UploadItem {
  id: string;
  name: string;
  date: Date;
  mediaCount: number;
  dataPoints: number;
  status: 'pending' | 'uploading' | 'uploaded' | 'failed';
  distance: number;
  avgIRI: number;
}

interface ManageUploadsScreenProps {
  uploads: UploadItem[];
  onUploadAll: () => void;
  onRetry: (id: string) => void;
  onDelete: (id: string) => void;
  onView: (id: string) => void;
}

export function ManageUploadsScreen({
  uploads,
  onUploadAll,
  onRetry,
  onDelete,
  onView
}: ManageUploadsScreenProps) {
  const getStatusChip = (status: UploadItem['status']) => {
    switch (status) {
      case 'pending':
        return <Chip label="Pending" size="small" icon={<Schedule />} sx={{ backgroundColor: 'var(--action-fit)', color: 'white' }} />;
      case 'uploading':
        return <Chip label="Uploading" size="small" color="primary" />;
      case 'uploaded':
        return <Chip label="Uploaded" size="small" icon={<CheckCircle />} sx={{ backgroundColor: 'var(--action-ok)', color: 'white' }} />;
      case 'failed':
        return <Chip label="Failed" size="small" icon={<Error />} sx={{ backgroundColor: 'var(--action-rec)', color: 'white' }} />;
    }
  };

  const pendingCount = uploads.filter(u => u.status === 'pending').length;

  return (
    <Box
      sx={{
        display: 'flex',
        flexDirection: 'column',
        minHeight: '100vh',
        backgroundColor: 'var(--background)',
        padding: 'var(--spacing-2)',
        pb: 10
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
        Manage Uploads
      </Typography>

      {pendingCount > 0 && (
        <Button
          fullWidth
          variant="contained"
          size="large"
          startIcon={<CloudUpload />}
          onClick={onUploadAll}
          sx={{
            backgroundColor: 'var(--primary)',
            mb: 3,
            padding: 'var(--spacing-1-5)',
            '&:hover': {
              backgroundColor: 'var(--dark-mint)'
            }
          }}
        >
          Upload All ({pendingCount})
        </Button>
      )}

      {uploads.length === 0 ? (
        <Paper 
          elevation={2} 
          sx={{ 
            p: 'var(--spacing-4)', 
            textAlign: 'center' 
          }}
        >
          <CloudUpload sx={{ fontSize: 64, color: 'var(--muted-foreground)', mb: 2 }} />
          <Typography variant="body1" sx={{ color: 'var(--muted-foreground)' }}>
            No surveys to upload
          </Typography>
        </Paper>
      ) : (
        <Stack spacing={2}>
          {uploads.map((item) => (
            <Paper key={item.id} elevation={2} sx={{ p: 'var(--spacing-2)' }}>
              <Box sx={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', mb: 2 }}>
                <Box sx={{ flex: 1 }}>
                  <Typography variant="subtitle1" sx={{ color: 'var(--foreground)', fontWeight: 600, mb: 0.5 }}>
                    {item.name || `Survey ${item.id.substring(0, 8)}`}
                  </Typography>
                  <Typography variant="caption" sx={{ color: 'var(--muted-foreground)' }}>
                    {item.date.toLocaleDateString()} {item.date.toLocaleTimeString()}
                  </Typography>
                </Box>
                {getStatusChip(item.status)}
              </Box>

              <Divider sx={{ mb: 2 }} />

              <Stack direction="row" spacing={3} sx={{ mb: 2 }}>
                <Box>
                  <Typography variant="caption" sx={{ color: 'var(--muted-foreground)' }}>
                    Distance
                  </Typography>
                  <Typography variant="body2" sx={{ fontWeight: 600 }}>
                    {(item.distance / 1000).toFixed(2)} km
                  </Typography>
                </Box>
                <Box>
                  <Typography variant="caption" sx={{ color: 'var(--muted-foreground)' }}>
                    Avg IRI
                  </Typography>
                  <Typography variant="body2" sx={{ fontWeight: 600 }}>
                    {item.avgIRI.toFixed(1)}
                  </Typography>
                </Box>
                <Box>
                  <Typography variant="caption" sx={{ color: 'var(--muted-foreground)' }}>
                    Media
                  </Typography>
                  <Typography variant="body2" sx={{ fontWeight: 600 }}>
                    {item.mediaCount}
                  </Typography>
                </Box>
                <Box>
                  <Typography variant="caption" sx={{ color: 'var(--muted-foreground)' }}>
                    Data Points
                  </Typography>
                  <Typography variant="body2" sx={{ fontWeight: 600 }}>
                    {item.dataPoints}
                  </Typography>
                </Box>
              </Stack>

              <Stack direction="row" spacing={1}>
                <Button
                  size="small"
                  variant="outlined"
                  startIcon={<Visibility />}
                  onClick={() => onView(item.id)}
                  sx={{
                    borderColor: 'var(--border)',
                    color: 'var(--foreground)',
                    fontSize: '0.75rem'
                  }}
                >
                  View
                </Button>
                {item.status === 'failed' && (
                  <Button
                    size="small"
                    variant="outlined"
                    startIcon={<Refresh />}
                    onClick={() => onRetry(item.id)}
                    sx={{
                      borderColor: 'var(--action-rec)',
                      color: 'var(--action-rec)',
                      fontSize: '0.75rem'
                    }}
                  >
                    Retry
                  </Button>
                )}
                <IconButton
                  size="small"
                  onClick={() => onDelete(item.id)}
                  sx={{ ml: 'auto', color: 'var(--action-rec)' }}
                >
                  <Delete fontSize="small" />
                </IconButton>
              </Stack>
            </Paper>
          ))}
        </Stack>
      )}
    </Box>
  );
}
