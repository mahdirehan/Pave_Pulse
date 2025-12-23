import React from 'react';
import { Paper, Box, Typography, Chip, Stack, IconButton } from '@mui/material';
import { Delete, PhotoCamera, Videocam, LocationOn } from '@mui/icons-material';
import { SensorDataType } from './SensorData';

export interface SurveyRecordType {
  id: string;
  type: 'photo' | 'video';
  blob: Blob;
  url: string;
  sensorData: SensorDataType;
  timestamp: number;
}

interface SurveyRecordProps {
  record: SurveyRecordType;
  onDelete: (id: string) => void;
}

export function SurveyRecord({ record, onDelete }: SurveyRecordProps) {
  const formatDate = (timestamp: number) => {
    const date = new Date(timestamp);
    return date.toLocaleString('en-US', {
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit'
    });
  };

  return (
    <Paper
      elevation={1}
      sx={{
        overflow: 'hidden',
        borderRadius: 'var(--radius-lg)',
        backgroundColor: 'var(--card)'
      }}
    >
      {/* Media Preview */}
      <Box
        sx={{
          position: 'relative',
          width: '100%',
          paddingTop: '56.25%', // 16:9 aspect ratio
          backgroundColor: 'var(--muted)',
          overflow: 'hidden'
        }}
      >
        {record.type === 'photo' ? (
          <img
            src={record.url}
            alt="Survey capture"
            style={{
              position: 'absolute',
              top: 0,
              left: 0,
              width: '100%',
              height: '100%',
              objectFit: 'cover'
            }}
          />
        ) : (
          <video
            src={record.url}
            controls
            style={{
              position: 'absolute',
              top: 0,
              left: 0,
              width: '100%',
              height: '100%',
              objectFit: 'cover'
            }}
          />
        )}
        
        {/* Type Badge */}
        <Chip
          icon={record.type === 'photo' ? <PhotoCamera /> : <Videocam />}
          label={record.type.toUpperCase()}
          size="small"
          sx={{
            position: 'absolute',
            top: 8,
            left: 8,
            backgroundColor: 'rgba(110, 196, 184, 0.9)',
            color: 'white'
          }}
        />
      </Box>

      {/* Details */}
      <Box sx={{ p: 2 }}>
        <Stack spacing={1.5}>
          {/* Timestamp */}
          <Typography variant="body2" sx={{ color: 'var(--card-foreground)' }}>
            {formatDate(record.timestamp)}
          </Typography>

          {/* GPS Coordinates */}
          {record.sensorData.latitude && record.sensorData.longitude && (
            <Box sx={{ display: 'flex', alignItems: 'flex-start', gap: 1 }}>
              <LocationOn sx={{ color: 'var(--primary)', fontSize: 18, mt: 0.2 }} />
              <Box>
                <Typography variant="caption" sx={{ color: 'var(--muted-foreground)', display: 'block' }}>
                  Lat: {record.sensorData.latitude.toFixed(6)}
                </Typography>
                <Typography variant="caption" sx={{ color: 'var(--muted-foreground)', display: 'block' }}>
                  Lng: {record.sensorData.longitude.toFixed(6)}
                </Typography>
                {record.sensorData.accuracy && (
                  <Typography variant="caption" sx={{ color: 'var(--muted-foreground)', display: 'block' }}>
                    Accuracy: ±{record.sensorData.accuracy.toFixed(1)}m
                  </Typography>
                )}
              </Box>
            </Box>
          )}

          {/* Acceleration Data */}
          <Box>
            <Typography variant="caption" sx={{ color: 'var(--muted-foreground)', display: 'block' }}>
              Acceleration: X={record.sensorData.accelerationX.toFixed(2)}, 
              Y={record.sensorData.accelerationY.toFixed(2)}, 
              Z={record.sensorData.accelerationZ.toFixed(2)} m/s²
            </Typography>
          </Box>

          {/* Delete Button */}
          <Box sx={{ display: 'flex', justifyContent: 'flex-end' }}>
            <IconButton
              onClick={() => onDelete(record.id)}
              size="small"
              sx={{
                color: 'var(--destructive)',
                '&:hover': {
                  backgroundColor: 'rgba(198, 123, 92, 0.1)'
                }
              }}
            >
              <Delete fontSize="small" />
            </IconButton>
          </Box>
        </Stack>
      </Box>
    </Paper>
  );
}
