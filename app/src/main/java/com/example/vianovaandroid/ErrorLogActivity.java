package com.example.vianovaandroid;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.vianovaandroid.telemetry.AppErrorLogger;
import com.example.vianovaandroid.telemetry.ErrorEntry;
import com.example.vianovaandroid.telemetry.ErrorKind;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ErrorLogActivity extends AppCompatActivity {

    public static final String EXTRA_SURVEY_ID = "extra_survey_id";

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private RecyclerView recyclerView;
    private TextView emptyText;
    private ErrorLogAdapter adapter;
    @Nullable private String surveyId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_error_log);

        surveyId = getIntent().getStringExtra(EXTRA_SURVEY_ID);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            if (surveyId != null) {
                getSupportActionBar().setTitle(R.string.error_log_survey_title);
            } else {
                getSupportActionBar().setTitle(R.string.error_log_title);
            }
        }

        recyclerView = findViewById(R.id.errorLogRecyclerView);
        emptyText = findViewById(R.id.emptyText);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ErrorLogAdapter(this::showDetailDialog);
        recyclerView.setAdapter(adapter);

        loadLogs();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ioExecutor.shutdown();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.error_log_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        if (item.getItemId() == R.id.action_export_errors) {
            exportLogs(null);
            return true;
        }
        if (item.getItemId() == R.id.action_export_crashes) {
            exportLogs(ErrorKind.CRASH);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void loadLogs() {
        ioExecutor.execute(() -> {
            List<ErrorEntry> entries;
            if (surveyId != null) {
                entries = AppErrorLogger.loadSurvey(this, surveyId);
            } else {
                entries = AppErrorLogger.loadGlobal(this);
            }
            runOnUiThread(() -> {
                adapter.setEntries(entries);
                boolean empty = entries.isEmpty();
                emptyText.setVisibility(empty ? View.VISIBLE : View.GONE);
                recyclerView.setVisibility(empty ? View.GONE : View.VISIBLE);
            });
        });
    }

    private void showDetailDialog(ErrorEntry entry) {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_error_detail, null);
        TextView detailText = dialogView.findViewById(R.id.errorDetailText);
        detailText.setText(buildDetailText(entry));
        new AlertDialog.Builder(this)
                .setTitle(R.string.error_log_detail_title)
                .setView(dialogView)
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.error_log_share_entry, (d, w) -> shareEntry(entry))
                .show();
    }

    private String buildDetailText(ErrorEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.error_log_detail_time)).append(": ").append(entry.timestamp).append('\n');
        sb.append(getString(R.string.error_log_detail_kind)).append(": ").append(entry.kind.name()).append('\n');
        sb.append(getString(R.string.error_log_detail_context)).append(": ")
                .append(entry.duringSurvey
                        ? getString(R.string.error_log_context_survey,
                        entry.surveyName != null ? entry.surveyName : entry.surveyId)
                        : getString(R.string.error_log_context_app))
                .append('\n');
        if (entry.component != null) {
            sb.append(getString(R.string.error_log_detail_component)).append(": ")
                    .append(entry.component).append('\n');
        }
        if (entry.thread != null) {
            sb.append(getString(R.string.error_log_detail_thread)).append(": ")
                    .append(entry.thread).append('\n');
        }
        if (entry.exception != null) {
            sb.append(getString(R.string.error_log_detail_exception)).append(": ")
                    .append(entry.exception).append('\n');
        }
        if (entry.message != null) {
            sb.append(getString(R.string.error_log_detail_message)).append(": ")
                    .append(entry.message).append('\n');
        }
        if (entry.appVersion != null) {
            sb.append(getString(R.string.error_log_detail_app_version)).append(": ")
                    .append(entry.appVersion).append('\n');
        }
        if (entry.deviceModel != null) {
            sb.append(getString(R.string.error_log_detail_device)).append(": ")
                    .append(entry.deviceModel).append('\n');
        }
        if (entry.androidVersion != null) {
            sb.append(getString(R.string.error_log_detail_android)).append(": ")
                    .append(entry.androidVersion).append('\n');
        }
        if (entry.stackTrace != null) {
            sb.append('\n').append(entry.stackTrace);
        }
        return sb.toString();
    }

    private void exportLogs(@Nullable ErrorKind kindFilter) {
        ioExecutor.execute(() -> {
            try {
                File exportFile;
                if (surveyId != null) {
                    exportFile = AppErrorLogger.exportSurveyToFile(this, surveyId, kindFilter);
                } else {
                    exportFile = AppErrorLogger.exportGlobalToFile(this, kindFilter);
                }
                if (exportFile == null) {
                    runOnUiThread(() -> Toast.makeText(
                            this, R.string.error_log_export_crashes_empty, Toast.LENGTH_SHORT).show());
                    return;
                }
                String subject = kindFilter == ErrorKind.CRASH
                        ? getString(R.string.error_log_export_crashes_subject)
                        : getString(R.string.error_log_export_subject);
                runOnUiThread(() -> shareExportFile(exportFile, subject));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(
                        this, R.string.error_log_export_failed, Toast.LENGTH_LONG).show());
            }
        });
    }

    private void shareEntry(ErrorEntry entry) {
        ioExecutor.execute(() -> {
            try {
                File exportFile = AppErrorLogger.exportEntryToFile(this, entry);
                runOnUiThread(() -> shareExportFile(
                        exportFile, getString(R.string.error_log_share_entry_subject)));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(
                        this, R.string.error_log_export_failed, Toast.LENGTH_LONG).show());
            }
        });
    }

    private void shareExportFile(File file, String subject) {
        Uri uri = FileProvider.getUriForFile(
                this,
                getPackageName() + ".provider",
                file);
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_STREAM, uri);
        share.putExtra(Intent.EXTRA_SUBJECT, subject);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, getString(R.string.error_log_export)));
    }
}
