import React, { useState } from 'react';
import {
  Box,
  Typography,
  Paper,
  Stack,
  TextField,
  Select,
  MenuItem,
  FormControl,
  InputLabel,
  Switch,
  FormControlLabel,
  Divider,
  Button,
  FormHelperText
} from '@mui/material';
import { Save } from '@mui/icons-material';

interface SettingsScreenProps {
  onSave: (settings: SettingsData) => void;
  currentSettings?: SettingsData;
}

export interface SettingsData {
  imei: string;
  vehicleType: 'car' | 'van' | 'truck';
  photoInterval: number;
  enableVideo: boolean;
  uploadOnWifiOnly: boolean;
  autoUpload: boolean;
}

export function SettingsScreen({ onSave, currentSettings }: SettingsScreenProps) {
  const [settings, setSettings] = useState<SettingsData>(
    currentSettings || {
      imei: '',
      vehicleType: 'car',
      photoInterval: 50,
      enableVideo: true,
      uploadOnWifiOnly: true,
      autoUpload: false
    }
  );

  const handleSave = () => {
    onSave(settings);
  };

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
        Settings
      </Typography>

      <Stack spacing={3}>
        {/* General Section */}
        <Paper elevation={2} sx={{ p: 'var(--spacing-2)' }}>
          <Typography variant="subtitle1" sx={{ mb: 2, color: 'var(--foreground)', fontWeight: 600 }}>
            General
          </Typography>
          <Divider sx={{ mb: 2 }} />
          
          <TextField
            fullWidth
            label="IMEI Number"
            value={settings.imei}
            onChange={(e) => setSettings({ ...settings, imei: e.target.value.replace(/\D/g, '') })}
            helperText="Device identifier"
            inputProps={{ maxLength: 15 }}
            sx={{ mb: 2 }}
          />

          <FormControl fullWidth>
            <InputLabel>Vehicle Type</InputLabel>
            <Select
              value={settings.vehicleType}
              onChange={(e) => setSettings({ ...settings, vehicleType: e.target.value as any })}
              label="Vehicle Type"
            >
              <MenuItem value="car">Car</MenuItem>
              <MenuItem value="van">Van</MenuItem>
              <MenuItem value="truck">Truck</MenuItem>
            </Select>
            <FormHelperText>Type of survey vehicle</FormHelperText>
          </FormControl>
        </Paper>

        {/* Data & Media Section */}
        <Paper elevation={2} sx={{ p: 'var(--spacing-2)' }}>
          <Typography variant="subtitle1" sx={{ mb: 2, color: 'var(--foreground)', fontWeight: 600 }}>
            Data & Media
          </Typography>
          <Divider sx={{ mb: 2 }} />
          
          <TextField
            fullWidth
            type="number"
            label="Photo Interval (meters)"
            value={settings.photoInterval}
            onChange={(e) => setSettings({ ...settings, photoInterval: parseInt(e.target.value) || 50 })}
            helperText="Distance between automatic photos"
            sx={{ mb: 2 }}
            InputProps={{
              inputProps: { min: 10, max: 500, step: 10 }
            }}
          />

          <FormControlLabel
            control={
              <Switch
                checked={settings.enableVideo}
                onChange={(e) => setSettings({ ...settings, enableVideo: e.target.checked })}
                sx={{
                  '& .MuiSwitch-switchBase.Mui-checked': {
                    color: 'var(--primary)'
                  },
                  '& .MuiSwitch-switchBase.Mui-checked + .MuiSwitch-track': {
                    backgroundColor: 'var(--primary)'
                  }
                }}
              />
            }
            label="Enable video recording"
            sx={{ mb: 2 }}
          />
        </Paper>

        {/* Sync Section */}
        <Paper elevation={2} sx={{ p: 'var(--spacing-2)' }}>
          <Typography variant="subtitle1" sx={{ mb: 2, color: 'var(--foreground)', fontWeight: 600 }}>
            Sync & Upload
          </Typography>
          <Divider sx={{ mb: 2 }} />
          
          <FormControlLabel
            control={
              <Switch
                checked={settings.uploadOnWifiOnly}
                onChange={(e) => setSettings({ ...settings, uploadOnWifiOnly: e.target.checked })}
                sx={{
                  '& .MuiSwitch-switchBase.Mui-checked': {
                    color: 'var(--primary)'
                  },
                  '& .MuiSwitch-switchBase.Mui-checked + .MuiSwitch-track': {
                    backgroundColor: 'var(--primary)'
                  }
                }}
              />
            }
            label="Upload on Wi-Fi only"
            sx={{ mb: 2 }}
          />

          <FormControlLabel
            control={
              <Switch
                checked={settings.autoUpload}
                onChange={(e) => setSettings({ ...settings, autoUpload: e.target.checked })}
                sx={{
                  '& .MuiSwitch-switchBase.Mui-checked': {
                    color: 'var(--primary)'
                  },
                  '& .MuiSwitch-switchBase.Mui-checked + .MuiSwitch-track': {
                    backgroundColor: 'var(--primary)'
                  }
                }}
              />
            }
            label="Automatic upload after survey"
          />
        </Paper>

        {/* Save Button */}
        <Button
          fullWidth
          variant="contained"
          size="large"
          startIcon={<Save />}
          onClick={handleSave}
          sx={{
            backgroundColor: 'var(--primary)',
            padding: 'var(--spacing-1-5)',
            '&:hover': {
              backgroundColor: 'var(--dark-mint)'
            }
          }}
        >
          Save Settings
        </Button>
      </Stack>
    </Box>
  );
}
