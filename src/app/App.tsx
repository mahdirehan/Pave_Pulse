import React, { useState, useEffect } from 'react';
import {
  ThemeProvider,
  createTheme,
  CssBaseline,
  AppBar,
  Toolbar,
  Typography,
  Box,
  BottomNavigation,
  BottomNavigationAction,
  IconButton,
  Drawer,
  List,
  ListItem,
  ListItemIcon,
  ListItemText,
  ListItemButton,
  Divider,
  Dialog,
  DialogTitle,
  DialogContent,
  DialogContentText,
  DialogActions,
  Button,
  Snackbar,
  Alert
} from '@mui/material';
import {
  Home,
  PlayArrow,
  CloudUpload,
  Settings,
  Menu as MenuIcon,
  Info,
  Assessment
} from '@mui/icons-material';
import logo from 'figma:asset/1565693a466ca5f42179493dc4185427e2f68bda.png';

// Import screens
import { SplashScreen } from './screens/SplashScreen';
import { OnboardingScreen } from './screens/OnboardingScreen';
import { CalibrationScreen } from './screens/CalibrationScreen';
import { SurveySetupScreen, SurveyMode } from './screens/SurveySetupScreen';
import { ActiveSurveyScreen, SurveyData } from './screens/ActiveSurveyScreen';
import { SettingsScreen, SettingsData } from './screens/SettingsScreen';
import { ManageUploadsScreen, UploadItem } from './screens/ManageUploadsScreen';
import { DeviceMountGuide } from './components/DeviceMountGuide';
import { VoicePrompt } from './components/VoicePrompt';

// Create Material Design 3 theme with Minted Linen colors + IRI/Action colors
const theme = createTheme({
  palette: {
    primary: {
      main: '#6EC4B8',
      dark: '#4A9B8E',
      contrastText: '#ffffff',
    },
    secondary: {
      main: '#E8DCC4',
      contrastText: '#3D4A3E',
    },
    background: {
      default: '#F5F0E8',
      paper: '#ffffff',
    },
    text: {
      primary: '#3D4A3E',
      secondary: '#8B7E74',
    },
    error: {
      main: '#D32F2F',
    },
    success: {
      main: '#388E3C',
    },
    warning: {
      main: '#FBC02D',
    },
  },
  typography: {
    fontFamily: "'Inter', 'Roboto', 'Helvetica Neue', Arial, sans-serif",
    h1: {
      fontSize: '1.25rem', // 20pt
      fontWeight: 600,
    },
    body1: {
      fontSize: '1rem', // 16pt
      fontWeight: 400,
    },
    caption: {
      fontSize: '0.75rem', // 12pt
      fontWeight: 300,
    },
  },
  shape: {
    borderRadius: 10,
  },
});

type AppScreen = 
  | 'splash'
  | 'onboarding'
  | 'home'
  | 'calibration'
  | 'survey-setup'
  | 'active-survey'
  | 'settings'
  | 'uploads';

function App() {
  const [currentScreen, setCurrentScreen] = useState<AppScreen>('splash');
  const [bottomNavValue, setBottomNavValue] = useState(0);
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [isCalibrated, setIsCalibrated] = useState(false);
  const [settings, setSettings] = useState<SettingsData>({
    imei: '',
    vehicleType: 'car',
    photoInterval: 50,
    enableVideo: true,
    uploadOnWifiOnly: true,
    autoUpload: false
  });
  const [uploads, setUploads] = useState<UploadItem[]>([]);
  const [currentSurveyMode, setCurrentSurveyMode] = useState<SurveyMode>('iri');
  const [completionDialog, setCompletionDialog] = useState(false);
  const [lastSurveyData, setLastSurveyData] = useState<SurveyData | null>(null);
  const [snackbar, setSnackbar] = useState({ open: false, message: '', severity: 'success' as 'success' | 'error' | 'info' });

  // Load settings and check onboarding status
  useEffect(() => {
    const savedSettings = localStorage.getItem('paveagent-settings');
    const hasOnboarded = localStorage.getItem('paveagent-onboarded');
    const savedUploads = localStorage.getItem('paveagent-uploads');

    if (savedSettings) {
      setSettings(JSON.parse(savedSettings));
    }

    if (savedUploads) {
      const parsed = JSON.parse(savedUploads);
      setUploads(parsed.map((u: any) => ({
        ...u,
        date: new Date(u.date)
      })));
    }

    // Skip splash if already onboarded
    if (hasOnboarded) {
      setCurrentScreen('home');
    }
  }, []);

  const handleSplashComplete = () => {
    const hasOnboarded = localStorage.getItem('paveagent-onboarded');
    setCurrentScreen(hasOnboarded ? 'home' : 'onboarding');
  };

  const handleOnboardingComplete = (imei: string) => {
    const newSettings = { ...settings, imei };
    setSettings(newSettings);
    localStorage.setItem('paveagent-settings', JSON.stringify(newSettings));
    localStorage.setItem('paveagent-onboarded', 'true');
    setCurrentScreen('home');
    showSnackbar('Welcome to Paveagent!', 'success');
  };

  const handleCalibrationComplete = () => {
    setIsCalibrated(true);
    setCurrentScreen('survey-setup');
    showSnackbar('Device calibrated successfully', 'success');
  };

  const handleStartSurvey = (mode: SurveyMode, name?: string) => {
    setCurrentSurveyMode(mode);
    setCurrentScreen('active-survey');
  };

  const handleSurveyStop = (data: SurveyData) => {
    setLastSurveyData(data);
    setCompletionDialog(true);
  };

  const handleSaveSurvey = () => {
    if (lastSurveyData) {
      const newUpload: UploadItem = {
        id: `survey-${Date.now()}`,
        name: `Survey ${new Date().toLocaleDateString()}`,
        date: new Date(),
        mediaCount: 0,
        dataPoints: lastSurveyData.dataPoints,
        status: 'pending',
        distance: lastSurveyData.distance,
        avgIRI: lastSurveyData.avgIRI
      };

      const updatedUploads = [newUpload, ...uploads];
      setUploads(updatedUploads);
      localStorage.setItem('paveagent-uploads', JSON.stringify(updatedUploads));
    }

    setCompletionDialog(false);
    setLastSurveyData(null);
    setCurrentScreen('home');
    setBottomNavValue(0);
    showSnackbar('Survey saved successfully', 'success');
  };

  const handleDiscardSurvey = () => {
    setCompletionDialog(false);
    setLastSurveyData(null);
    setCurrentScreen('home');
    setBottomNavValue(0);
    showSnackbar('Survey discarded', 'info');
  };

  const handleSaveSettings = (newSettings: SettingsData) => {
    setSettings(newSettings);
    localStorage.setItem('paveagent-settings', JSON.stringify(newSettings));
    setCurrentScreen('home');
    setBottomNavValue(0);
    showSnackbar('Settings saved', 'success');
  };

  const handleUploadAll = () => {
    showSnackbar('Upload feature coming soon with Supabase integration', 'info');
  };

  const handleRetryUpload = (id: string) => {
    showSnackbar('Retry upload coming soon', 'info');
  };

  const handleDeleteUpload = (id: string) => {
    const updatedUploads = uploads.filter(u => u.id !== id);
    setUploads(updatedUploads);
    localStorage.setItem('paveagent-uploads', JSON.stringify(updatedUploads));
    showSnackbar('Survey deleted', 'info');
  };

  const handleViewUpload = (id: string) => {
    showSnackbar('View details coming soon', 'info');
  };

  const showSnackbar = (message: string, severity: 'success' | 'error' | 'info') => {
    setSnackbar({ open: true, message, severity });
  };

  const handleBottomNavChange = (event: React.SyntheticEvent, newValue: number) => {
    setBottomNavValue(newValue);
    switch (newValue) {
      case 0:
        setCurrentScreen('home');
        break;
      case 1:
        setCurrentScreen('uploads');
        break;
      case 2:
        setCurrentScreen('settings');
        break;
    }
  };

  const renderScreen = () => {
    switch (currentScreen) {
      case 'splash':
        return <SplashScreen onComplete={handleSplashComplete} />;
      case 'onboarding':
        return <OnboardingScreen onComplete={handleOnboardingComplete} />;
      case 'calibration':
        return (
          <CalibrationScreen
            onComplete={handleCalibrationComplete}
            onCancel={() => setCurrentScreen('survey-setup')}
          />
        );
      case 'survey-setup':
        return (
          <SurveySetupScreen
            onStartSurvey={handleStartSurvey}
            onCalibrate={() => setCurrentScreen('calibration')}
            isCalibrated={isCalibrated}
          />
        );
      case 'active-survey':
        return (
          <ActiveSurveyScreen
            mode={currentSurveyMode}
            onStop={handleSurveyStop}
          />
        );
      case 'settings':
        return (
          <SettingsScreen
            onSave={handleSaveSettings}
            currentSettings={settings}
          />
        );
      case 'uploads':
        return (
          <ManageUploadsScreen
            uploads={uploads}
            onUploadAll={handleUploadAll}
            onRetry={handleRetryUpload}
            onDelete={handleDeleteUpload}
            onView={handleViewUpload}
          />
        );
      case 'home':
      default:
        return (
          <Box
            sx={{
              display: 'flex',
              flexDirection: 'column',
              minHeight: 'calc(100vh - 120px)',
              padding: 'var(--spacing-2)',
              pb: 10
            }}
          >
            <Typography 
              variant="h1" 
              sx={{ 
                mb: 3, 
                mt: 2,
                color: 'var(--foreground)'
              }}
            >
              Dashboard
            </Typography>

            <Box
              sx={{
                display: 'grid',
                gridTemplateColumns: 'repeat(2, 1fr)',
                gap: 2,
                mb: 3
              }}
            >
              <Box
                sx={{
                  p: 3,
                  backgroundColor: 'var(--card)',
                  borderRadius: 'var(--radius-lg)',
                  textAlign: 'center',
                  boxShadow: 1
                }}
              >
                <Typography variant="h3" sx={{ color: 'var(--primary)', mb: 1 }}>
                  {uploads.length}
                </Typography>
                <Typography variant="body2" sx={{ color: 'var(--muted-foreground)' }}>
                  Total Surveys
                </Typography>
              </Box>

              <Box
                sx={{
                  p: 3,
                  backgroundColor: 'var(--card)',
                  borderRadius: 'var(--radius-lg)',
                  textAlign: 'center',
                  boxShadow: 1
                }}
              >
                <Typography variant="h3" sx={{ color: 'var(--action-ok)', mb: 1 }}>
                  {uploads.filter(u => u.status === 'uploaded').length}
                </Typography>
                <Typography variant="body2" sx={{ color: 'var(--muted-foreground)' }}>
                  Uploaded
                </Typography>
              </Box>
            </Box>

            <Button
              fullWidth
              variant="contained"
              size="large"
              startIcon={<PlayArrow />}
              onClick={() => setCurrentScreen('survey-setup')}
              sx={{
                backgroundColor: 'var(--action-rec)',
                color: 'white',
                padding: 'var(--spacing-2)',
                fontSize: '1.1rem',
                mb: 2,
                '&:hover': {
                  backgroundColor: '#B71C1C'
                }
              }}
            >
              Start New Survey
            </Button>

            <Button
              fullWidth
              variant="outlined"
              size="large"
              startIcon={<Assessment />}
              onClick={() => {
                setBottomNavValue(1);
                setCurrentScreen('uploads');
              }}
              sx={{
                borderColor: 'var(--primary)',
                color: 'var(--primary)',
                padding: 'var(--spacing-1-5)',
                '&:hover': {
                  backgroundColor: 'rgba(110, 196, 184, 0.1)'
                }
              }}
            >
              View Surveys
            </Button>
          </Box>
        );
    }
  };

  const showAppBar = !['splash', 'onboarding', 'active-survey'].includes(currentScreen);
  const showBottomNav = ['home', 'uploads', 'settings'].includes(currentScreen);

  const appContent = (
    <>
      <CssBaseline />
      <Box sx={{ minHeight: '100vh', backgroundColor: 'var(--background)' }}>
        {/* App Bar */}
        {showAppBar && (
          <AppBar position="sticky" sx={{ backgroundColor: 'var(--primary)' }}>
            <Toolbar>
              <IconButton
                edge="start"
                color="inherit"
                onClick={() => setDrawerOpen(true)}
                sx={{ mr: 2 }}
              >
                <MenuIcon />
              </IconButton>
              <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, flexGrow: 1 }}>
                <img 
                  src={logo} 
                  alt="Paveagent Logo" 
                  style={{ 
                    height: '32px', 
                    width: '32px',
                    objectFit: 'contain'
                  }} 
                />
                <Typography variant="h6" component="div">
                  Paveagent
                </Typography>
              </Box>
              <IconButton color="inherit" onClick={() => showSnackbar('Paveagent v1.0.0 - Road Survey Application', 'info')}>
                <Info />
              </IconButton>
            </Toolbar>
          </AppBar>
        )}

        {/* Main Content */}
        {renderScreen()}

        {/* Bottom Navigation */}
        {showBottomNav && (
          <BottomNavigation
            value={bottomNavValue}
            onChange={handleBottomNavChange}
            showLabels
            sx={{
              position: 'fixed',
              bottom: 0,
              left: 0,
              right: 0,
              borderTop: '1px solid var(--border)',
              backgroundColor: 'var(--card)',
              height: 64
            }}
          >
            <BottomNavigationAction
              label="Home"
              icon={<Home />}
            />
            <BottomNavigationAction
              label="Uploads"
              icon={<CloudUpload />}
            />
            <BottomNavigationAction
              label="Settings"
              icon={<Settings />}
            />
          </BottomNavigation>
        )}

        {/* Drawer Menu */}
        <Drawer
          anchor="left"
          open={drawerOpen}
          onClose={() => setDrawerOpen(false)}
        >
          <Box sx={{ width: 280, p: 2 }}>
            <Box sx={{ display: 'flex', alignItems: 'center', gap: 1.5, mb: 2 }}>
              <img 
                src={logo} 
                alt="Paveagent Logo" 
                style={{ 
                  height: '40px', 
                  width: '40px',
                  objectFit: 'contain'
                }} 
              />
              <Typography variant="h6" sx={{ color: 'var(--primary)' }}>
                Paveagent
              </Typography>
            </Box>
            <Divider sx={{ mb: 2 }} />
            <List>
              <ListItemButton onClick={() => { setCurrentScreen('home'); setBottomNavValue(0); setDrawerOpen(false); }}>
                <ListItemIcon><Home /></ListItemIcon>
                <ListItemText primary="Home" />
              </ListItemButton>
              <ListItemButton onClick={() => { setCurrentScreen('survey-setup'); setDrawerOpen(false); }}>
                <ListItemIcon><PlayArrow /></ListItemIcon>
                <ListItemText primary="Start Survey" />
              </ListItemButton>
              <ListItemButton onClick={() => { setCurrentScreen('uploads'); setBottomNavValue(1); setDrawerOpen(false); }}>
                <ListItemIcon><CloudUpload /></ListItemIcon>
                <ListItemText primary="Manage Uploads" />
              </ListItemButton>
              <ListItemButton onClick={() => { setCurrentScreen('settings'); setBottomNavValue(2); setDrawerOpen(false); }}>
                <ListItemIcon><Settings /></ListItemIcon>
                <ListItemText primary="Settings" />
              </ListItemButton>
              <Divider sx={{ my: 2 }} />
              <ListItem>
                <ListItemText
                  primary="Version"
                  secondary="1.0.0"
                />
              </ListItem>
              <ListItem>
                <ListItemText
                  primary="Device IMEI"
                  secondary={settings.imei || 'Not set'}
                />
              </ListItem>
            </List>
          </Box>
        </Drawer>

        {/* Survey Completion Dialog */}
        <Dialog open={completionDialog} onClose={() => {}}>
          <DialogTitle>Survey Complete</DialogTitle>
          <DialogContent>
            <DialogContentText>
              Survey recorded successfully!
            </DialogContentText>
            {lastSurveyData && (
              <Box sx={{ mt: 2 }}>
                <Typography variant="body2"><strong>Duration:</strong> {Math.floor(lastSurveyData.duration / 60)}m {lastSurveyData.duration % 60}s</Typography>
                <Typography variant="body2"><strong>Distance:</strong> {(lastSurveyData.distance / 1000).toFixed(2)} km</Typography>
                <Typography variant="body2"><strong>Avg IRI:</strong> {lastSurveyData.avgIRI.toFixed(2)}</Typography>
                <Typography variant="body2"><strong>Max IRI:</strong> {lastSurveyData.maxIRI.toFixed(2)}</Typography>
                <Typography variant="body2"><strong>Data Points:</strong> {lastSurveyData.dataPoints}</Typography>
              </Box>
            )}
          </DialogContent>
          <DialogActions>
            <Button onClick={handleDiscardSurvey} color="error">
              Discard
            </Button>
            <Button onClick={handleSaveSurvey} variant="contained" autoFocus>
              Save & Upload Later
            </Button>
          </DialogActions>
        </Dialog>

        {/* Snackbar Notifications */}
        <Snackbar
          open={snackbar.open}
          autoHideDuration={3000}
          onClose={() => setSnackbar({ ...snackbar, open: false })}
          anchorOrigin={{ vertical: 'bottom', horizontal: 'center' }}
        >
          <Alert 
            onClose={() => setSnackbar({ ...snackbar, open: false })} 
            severity={snackbar.severity}
            sx={{ width: '100%' }}
          >
            {snackbar.message}
          </Alert>
        </Snackbar>
      </Box>
    </>
  );

  return (
    <ThemeProvider theme={theme}>
      {appContent}
    </ThemeProvider>
  );
}

export default App;