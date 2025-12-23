package com.example.vianovaandroid;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.gms.maps.model.LatLng;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import android.app.ProgressDialog;
import org.json.JSONObject;
import com.example.vianovaandroid.data.SupabaseClient;
import com.example.vianovaandroid.data.SurveyData;
import android.content.SharedPreferences;
import android.content.Context;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONException;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import java.nio.file.Files;

public class SurveyHistoryActivity extends AppCompatActivity {
    private static final String TAG = "SurveyHistoryActivity";
    private RecyclerView recyclerView;
    private SurveyAdapter adapter;
    private List<SurveyData> surveys;
    private TextView noSurveysText;
    private SupabaseClient supabaseClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_survey_history);

        // Setup toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        getSupportActionBar().setTitle("Survey History");

        // Initialize views
        recyclerView = findViewById(R.id.surveyRecyclerView);
        noSurveysText = findViewById(R.id.noSurveysText);
        
        // Initialize SupabaseClient
        supabaseClient = new SupabaseClient(this);
        
        // Initialize surveys list
        surveys = new ArrayList<>();
        
        // Setup RecyclerView
        setupRecyclerView();
        
        // Load saved surveys
        loadSavedSurveys();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.survey_history_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        } else if (item.getItemId() == R.id.action_clear_all) {
            showClearAllConfirmationDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showClearAllConfirmationDialog() {
        new AlertDialog.Builder(this)
            .setTitle("Clear All Surveys")
            .setMessage("Are you sure you want to delete all surveys? This action cannot be undone.")
            .setPositiveButton("Clear All", (dialog, which) -> clearAllSurveys())
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void clearAllSurveys() {
        File surveysDir = new File(getExternalFilesDir(null), "surveys");
        if (surveysDir.exists()) {
            deleteRecursive(surveysDir);
            // Recreate the surveys directory
            surveysDir.mkdirs();
        }
        surveys.clear();
        adapter.notifyDataSetChanged();
        updateEmptyState();
        Toast.makeText(this, "All surveys cleared", Toast.LENGTH_SHORT).show();
    }

    private void deleteSurvey(SurveyData survey) {
        try {
            File surveysDir = new File(getExternalFilesDir(null), "surveys");
            File surveyDir = new File(surveysDir, survey.getSurveyId());
            if (surveyDir.exists()) {
                deleteRecursive(surveyDir);
            }
            Toast.makeText(this, "Survey deleted", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Log.e(TAG, "Error deleting survey: " + e.getMessage());
            Toast.makeText(this, "Error deleting survey", Toast.LENGTH_SHORT).show();
        }
    }

    private void deleteRecursive(File fileOrDirectory) {
        if (fileOrDirectory.isDirectory()) {
            File[] files = fileOrDirectory.listFiles();
            if (files != null) {
                for (File child : files) {
                    deleteRecursive(child);
                }
            }
        }
        fileOrDirectory.delete();
    }

    private void setupRecyclerView() {
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        adapter = new SurveyAdapter(surveys);
        recyclerView.setAdapter(adapter);

        // Add swipe to delete functionality
        ItemTouchHelper.SimpleCallback swipeCallback = new ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                int position = viewHolder.getAdapterPosition();
                SurveyData surveyToDelete = surveys.get(position);
                
                // Show confirmation dialog
                new AlertDialog.Builder(SurveyHistoryActivity.this)
                    .setTitle("Delete Survey")
                    .setMessage("Are you sure you want to delete this survey?")
                    .setPositiveButton("Delete", (dialog, which) -> {
                        deleteSurvey(surveyToDelete);
                        surveys.remove(position);
                        adapter.notifyItemRemoved(position);
                        updateEmptyState();
                    })
                    .setNegativeButton("Cancel", (dialog, which) -> {
                        // Restore the item if user cancels
                        adapter.notifyItemChanged(position);
                    })
                    .show();
            }
        };

        new ItemTouchHelper(swipeCallback).attachToRecyclerView(recyclerView);
    }

    private void loadSavedSurveys() {
        try {
            File surveysDir = new File(getExternalFilesDir(null), "surveys");
            Log.d(TAG, "Loading surveys from: " + surveysDir.getAbsolutePath());
            
            if (!surveysDir.exists() || !surveysDir.isDirectory()) {
                Log.d(TAG, "Surveys directory does not exist");
                updateEmptyState();
                return;
            }

            // Clear existing surveys
            surveys.clear();

            File[] surveyDirs = surveysDir.listFiles();
            Log.d(TAG, "Found " + (surveyDirs != null ? surveyDirs.length : 0) + " survey directories");
            
            if (surveyDirs == null) {
                Log.d(TAG, "No survey directories found");
                updateEmptyState();
                return;
            }

            for (File surveyDir : surveyDirs) {
                if (surveyDir.isDirectory()) {
                    Log.d(TAG, "Checking survey directory: " + surveyDir.getName());
                    File metadataFile = new File(surveyDir, "metadata.json");
                    if (metadataFile.exists()) {
                        Log.d(TAG, "Found metadata file: " + metadataFile.getAbsolutePath());
                        try {
                            StringBuilder content = new StringBuilder();
                            BufferedReader reader = new BufferedReader(new FileReader(metadataFile));
                            String line;
                            while ((line = reader.readLine()) != null) {
                                content.append(line);
                            }
                            reader.close();

                            Log.d(TAG, "Parsing metadata for survey: " + surveyDir.getName());
                            JSONObject metadata = new JSONObject(content.toString());
                            
                            SurveyData survey = new SurveyData();
                            survey.setSurveyId(metadata.getString("surveyId"));
                            survey.setSurveyName(metadata.getString("surveyName"));
                            
                            // Parse startTime - handle both string format and long format for backward compatibility
                            String startTimeStr = metadata.getString("startTime");
                            Date startTime;
                            try {
                                // Try to parse as long (milliseconds) first for backward compatibility
                                long startTimeMs = Long.parseLong(startTimeStr);
                                startTime = new Date(startTimeMs);
                            } catch (NumberFormatException e) {
                                // If not a number, try to parse as formatted string
                                try {
                                    SimpleDateFormat timeFormat = new SimpleDateFormat("MMM dd, yyyy h:mm:ss a", Locale.US);
                                    startTime = timeFormat.parse(startTimeStr);
                                } catch (Exception parseException) {
                                    Log.e(TAG, "Error parsing startTime: " + startTimeStr, parseException);
                                    startTime = new Date(); // Use current time as fallback
                                }
                            }
                            survey.setStartTime(startTime);
                            
                            survey.setAverageSpeed((float) metadata.getDouble("averageSpeed"));
                            survey.setAverageVerticalAcceleration((float) metadata.getDouble("averageVerticalAcceleration"));
                            
                            surveys.add(survey);
                            Log.d(TAG, "Successfully loaded survey: " + survey.getSurveyName() + " (ID: " + survey.getSurveyId() + ")");
                        } catch (Exception e) {
                            Log.e(TAG, "Error loading survey from " + metadataFile.getPath(), e);
                        }
                    }
                }
            }

            // Sort surveys by date (newest first)
            Collections.sort(surveys, (s1, s2) -> s2.getStartTime().compareTo(s1.getStartTime()));
            
            Log.d(TAG, "Loaded " + surveys.size() + " surveys");
            
            // Update UI
            runOnUiThread(() -> {
                updateEmptyState();
                adapter.notifyDataSetChanged();
            });

        } catch (Exception e) {
            Log.e(TAG, "Error loading surveys", e);
            Toast.makeText(this, "Error loading surveys: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void updateEmptyState() {
        if (surveys.isEmpty()) {
            noSurveysText.setVisibility(View.VISIBLE);
            recyclerView.setVisibility(View.GONE);
        } else {
            noSurveysText.setVisibility(View.GONE);
            recyclerView.setVisibility(View.VISIBLE);
        }
    }

    private void downloadKml(SurveyData survey) {
        try {
            File surveysDir = new File(getExternalFilesDir(null), "surveys");
            File surveyDir = new File(surveysDir, survey.getSurveyId());
            File kmlFile = new File(surveyDir, survey.getSurveyId() + ".kml");
            
            if (kmlFile.exists()) {
                // Use FileProvider to create a content URI
                Uri fileUri = FileProvider.getUriForFile(
                    this,
                    getApplicationContext().getPackageName() + ".provider",
                    kmlFile
                );

                // Create share intent
                Intent shareIntent = new Intent(Intent.ACTION_SEND);
                shareIntent.setType("application/vnd.google-earth.kml+xml");
                shareIntent.putExtra(Intent.EXTRA_STREAM, fileUri);
                shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                // Start the sharing activity
                startActivity(Intent.createChooser(shareIntent, "Share KML File"));
            } else {
                Toast.makeText(this, "KML file not found", Toast.LENGTH_SHORT).show();
                Log.e(TAG, "KML file not found at path: " + kmlFile.getAbsolutePath());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error downloading KML: " + e.getMessage());
            Toast.makeText(this, "Error downloading KML: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void downloadMetadata(SurveyData survey) {
        try {
            File surveysDir = new File(getExternalFilesDir(null), "surveys");
            File surveyDir = new File(surveysDir, survey.getSurveyId());
            File metadataFile = new File(surveyDir, "metadata.json");
            
            if (metadataFile.exists()) {
                // Use FileProvider to create a content URI
                Uri fileUri = FileProvider.getUriForFile(
                    this,
                    getApplicationContext().getPackageName() + ".provider",
                    metadataFile
                );

                // Create share intent
                Intent shareIntent = new Intent(Intent.ACTION_SEND);
                shareIntent.setType("application/json");
                shareIntent.putExtra(Intent.EXTRA_STREAM, fileUri);
                shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                // Start the sharing activity
                startActivity(Intent.createChooser(shareIntent, "Share Metadata File"));
            } else {
                Toast.makeText(this, "Metadata file not found", Toast.LENGTH_SHORT).show();
                Log.e(TAG, "Metadata file not found at path: " + metadataFile.getAbsolutePath());
            }
        } catch (Exception e) {
            Log.e(TAG, "Error downloading metadata: " + e.getMessage());
            Toast.makeText(this, "Error downloading metadata: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void uploadToCloud(SurveyData survey) {
        if (supabaseClient == null) {
            supabaseClient = new SupabaseClient(this);
        }
        
        supabaseClient.uploadSurveyData(survey, new SupabaseClient.SupabaseCallback() {
            @Override
            public void onSuccess(JSONObject result) {
                runOnUiThread(() -> 
                    Toast.makeText(SurveyHistoryActivity.this, 
                        "Survey uploaded successfully", Toast.LENGTH_SHORT).show());
            }

            @Override
            public void onError(String error) {
                runOnUiThread(() -> 
                    Toast.makeText(SurveyHistoryActivity.this, 
                        "Upload failed: " + error, Toast.LENGTH_SHORT).show());
            }
        });
    }

    // Inner class for the adapter
    private class SurveyAdapter extends RecyclerView.Adapter<SurveyAdapter.ViewHolder> {
        private final List<SurveyData> surveys;

        public SurveyAdapter(List<SurveyData> surveys) {
            this.surveys = surveys;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.survey_list_item, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            SurveyData survey = surveys.get(position);
            holder.bind(survey);
        }

        @Override
        public int getItemCount() {
            return surveys.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            private final TextView surveyName;
            private final TextView surveyId;
            private final TextView surveyDate;
            private final TextView avgSpeed;
            private final TextView avgVerticalAcc;
            private final Button downloadKmlButton;
            private final Button downloadMetadataButton;
            private final Button uploadToCloudButton;

            ViewHolder(View view) {
                super(view);
                surveyName = view.findViewById(R.id.surveyName);
                surveyId = view.findViewById(R.id.surveyId);
                surveyDate = view.findViewById(R.id.surveyDate);
                avgSpeed = view.findViewById(R.id.avgSpeed);
                avgVerticalAcc = view.findViewById(R.id.avgVerticalAcc);
                downloadKmlButton = view.findViewById(R.id.downloadKmlButton);
                downloadMetadataButton = view.findViewById(R.id.downloadMetadataButton);
                uploadToCloudButton = view.findViewById(R.id.uploadToCloudButton);
            }

            void bind(SurveyData survey) {
                surveyName.setText(survey.getSurveyName());
                surveyId.setText("Survey ID: " + survey.getSurveyId());
                surveyDate.setText(new SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.US)
                    .format(survey.getStartTime()));
                
                avgSpeed.setText(String.format(Locale.US, "Avg Speed: %.1f km/h", 
                    survey.getAverageSpeed()));
                avgVerticalAcc.setText(String.format(Locale.US, "Avg Vertical Acc: %.1f m/s²", 
                    survey.getAverageVerticalAcceleration()));

                downloadKmlButton.setOnClickListener(v -> SurveyHistoryActivity.this.downloadKml(survey));
                downloadMetadataButton.setOnClickListener(v -> SurveyHistoryActivity.this.downloadMetadata(survey));
                uploadToCloudButton.setOnClickListener(v -> SurveyHistoryActivity.this.uploadToCloud(survey));
            }
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();  // This will properly close the activity
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadSavedSurveys();  // Reload surveys when activity resumes
    }

    // Add this method to force refresh the list
    private void refreshSurveyList() {
        loadSavedSurveys();
    }
} 