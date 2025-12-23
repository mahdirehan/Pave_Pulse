import React, { useRef, useState, useEffect } from 'react';
import { Box, IconButton, Fab, Stack, Chip } from '@mui/material';
import { 
  CameraAlt, 
  Videocam, 
  FlipCameraAndroid, 
  Close,
  CheckCircle
} from '@mui/icons-material';

interface CameraCaptureProps {
  mode: 'photo' | 'video';
  onCapture: (blob: Blob, type: 'photo' | 'video') => void;
  onClose: () => void;
}

export function CameraCapture({ mode, onCapture, onClose }: CameraCaptureProps) {
  const videoRef = useRef<HTMLVideoElement>(null);
  const mediaRecorderRef = useRef<MediaRecorder | null>(null);
  const [stream, setStream] = useState<MediaStream | null>(null);
  const [isRecording, setIsRecording] = useState(false);
  const [facingMode, setFacingMode] = useState<'user' | 'environment'>('environment');
  const [recordingTime, setRecordingTime] = useState(0);
  const recordingIntervalRef = useRef<NodeJS.Timeout | null>(null);

  useEffect(() => {
    startCamera();
    return () => {
      stopCamera();
    };
  }, [facingMode]);

  useEffect(() => {
    if (isRecording) {
      recordingIntervalRef.current = setInterval(() => {
        setRecordingTime(prev => prev + 1);
      }, 1000);
    } else {
      if (recordingIntervalRef.current) {
        clearInterval(recordingIntervalRef.current);
      }
      setRecordingTime(0);
    }
    return () => {
      if (recordingIntervalRef.current) {
        clearInterval(recordingIntervalRef.current);
      }
    };
  }, [isRecording]);

  const startCamera = async () => {
    try {
      const mediaStream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode },
        audio: mode === 'video'
      });
      setStream(mediaStream);
      if (videoRef.current) {
        videoRef.current.srcObject = mediaStream;
      }
    } catch (error) {
      console.error('Error accessing camera:', error);
    }
  };

  const stopCamera = () => {
    if (stream) {
      stream.getTracks().forEach(track => track.stop());
    }
  };

  const capturePhoto = () => {
    if (videoRef.current) {
      const canvas = document.createElement('canvas');
      canvas.width = videoRef.current.videoWidth;
      canvas.height = videoRef.current.videoHeight;
      const ctx = canvas.getContext('2d');
      if (ctx) {
        ctx.drawImage(videoRef.current, 0, 0);
        canvas.toBlob((blob) => {
          if (blob) {
            onCapture(blob, 'photo');
            stopCamera();
            onClose();
          }
        }, 'image/jpeg', 0.95);
      }
    }
  };

  const startRecording = () => {
    if (stream) {
      const mediaRecorder = new MediaRecorder(stream, {
        mimeType: 'video/webm'
      });
      const chunks: Blob[] = [];

      mediaRecorder.ondataavailable = (event) => {
        if (event.data.size > 0) {
          chunks.push(event.data);
        }
      };

      mediaRecorder.onstop = () => {
        const blob = new Blob(chunks, { type: 'video/webm' });
        onCapture(blob, 'video');
        stopCamera();
        onClose();
      };

      mediaRecorderRef.current = mediaRecorder;
      mediaRecorder.start();
      setIsRecording(true);
    }
  };

  const stopRecording = () => {
    if (mediaRecorderRef.current && isRecording) {
      mediaRecorderRef.current.stop();
      setIsRecording(false);
    }
  };

  const toggleCamera = () => {
    setFacingMode(prev => prev === 'user' ? 'environment' : 'user');
  };

  const formatTime = (seconds: number) => {
    const mins = Math.floor(seconds / 60);
    const secs = seconds % 60;
    return `${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}`;
  };

  return (
    <Box
      sx={{
        position: 'fixed',
        top: 0,
        left: 0,
        right: 0,
        bottom: 0,
        backgroundColor: '#000',
        zIndex: 9999,
        display: 'flex',
        flexDirection: 'column'
      }}
    >
      {/* Header */}
      <Box
        sx={{
          position: 'absolute',
          top: 0,
          left: 0,
          right: 0,
          p: 2,
          zIndex: 10,
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          background: 'linear-gradient(180deg, rgba(0,0,0,0.5) 0%, transparent 100%)'
        }}
      >
        <IconButton onClick={onClose} sx={{ color: 'white' }}>
          <Close />
        </IconButton>
        {isRecording && (
          <Chip
            label={formatTime(recordingTime)}
            sx={{ 
              backgroundColor: 'rgba(220, 53, 69, 0.9)',
              color: 'white'
            }}
          />
        )}
        <IconButton onClick={toggleCamera} sx={{ color: 'white' }}>
          <FlipCameraAndroid />
        </IconButton>
      </Box>

      {/* Video Preview */}
      <video
        ref={videoRef}
        autoPlay
        playsInline
        muted
        style={{
          width: '100%',
          height: '100%',
          objectFit: 'cover'
        }}
      />

      {/* Controls */}
      <Box
        sx={{
          position: 'absolute',
          bottom: 0,
          left: 0,
          right: 0,
          p: 4,
          display: 'flex',
          justifyContent: 'center',
          alignItems: 'center',
          background: 'linear-gradient(0deg, rgba(0,0,0,0.5) 0%, transparent 100%)'
        }}
      >
        {mode === 'photo' ? (
          <Fab
            onClick={capturePhoto}
            sx={{
              backgroundColor: 'white',
              width: 70,
              height: 70,
              '&:hover': {
                backgroundColor: '#f0f0f0'
              }
            }}
          >
            <CameraAlt sx={{ fontSize: 32, color: 'var(--primary)' }} />
          </Fab>
        ) : (
          <Fab
            onClick={isRecording ? stopRecording : startRecording}
            sx={{
              backgroundColor: isRecording ? '#dc3545' : 'white',
              width: 70,
              height: 70,
              '&:hover': {
                backgroundColor: isRecording ? '#c82333' : '#f0f0f0'
              }
            }}
          >
            {isRecording ? (
              <CheckCircle sx={{ fontSize: 32, color: 'white' }} />
            ) : (
              <Videocam sx={{ fontSize: 32, color: 'var(--primary)' }} />
            )}
          </Fab>
        )}
      </Box>
    </Box>
  );
}
