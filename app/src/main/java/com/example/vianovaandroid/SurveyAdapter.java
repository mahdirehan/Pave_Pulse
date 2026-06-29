package com.example.vianovaandroid;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;
import com.example.vianovaandroid.data.SurveyData;
import com.example.vianovaandroid.survey.SurveyPersistence;

public class SurveyAdapter extends RecyclerView.Adapter<SurveyAdapter.SurveyViewHolder> {
    private List<SurveyData> surveys;
    private OnSurveyClickListener listener;
    private SimpleDateFormat dateFormat = new SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault());

    public interface OnSurveyClickListener {
        void onSurveyClick(SurveyData survey);
        void onUploadSurvey(SurveyData survey);
        void onDownloadKml(SurveyData survey);
        void onDownloadMetadata(SurveyData survey);
        void onDeleteSurvey(SurveyData survey, int position);
    }

    public SurveyAdapter(List<SurveyData> surveys, OnSurveyClickListener listener) {
        this.surveys = surveys;
        this.listener = listener;
    }

    @NonNull
    @Override
    public SurveyViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_survey, parent, false);
        return new SurveyViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull SurveyViewHolder holder, int position) {
        SurveyData survey = surveys.get(position);
        holder.nameText.setText(survey.getSurveyName());
        if (holder.recoveredBadge != null) {
            if (SurveyPersistence.RECOVERY_STATUS_RECOVERED.equals(survey.getRecoveryStatus())) {
                holder.recoveredBadge.setVisibility(View.VISIBLE);
            } else {
                holder.recoveredBadge.setVisibility(View.GONE);
            }
        }
        holder.dateText.setText(dateFormat.format(survey.getStartTime()));
        
        // Set survey ID
        holder.surveyIdText.setText("Survey ID: " + survey.getSurveyId());
        
        // Set stats
        String stats = String.format(Locale.getDefault(),
                "Avg Speed: %.1f km/h\nAvg Vertical Acc: %.1f m/s²",
                survey.getAverageSpeed(), 
                survey.getAverageVerticalAcceleration());
        holder.statsText.setText(stats);

        // Set click listeners
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onSurveyClick(survey);
            }
        });
        holder.downloadKmlButton.setOnClickListener(v -> {
            if (listener != null) listener.onDownloadKml(survey);
        });
        holder.downloadMetadataButton.setOnClickListener(v -> {
            if (listener != null) listener.onDownloadMetadata(survey);
        });
        holder.uploadButton.setOnClickListener(v -> {
            if (listener != null) listener.onUploadSurvey(survey);
        });

        // Add swipe to delete functionality
        holder.itemView.setOnLongClickListener(v -> {
            if (listener != null) {
                listener.onDeleteSurvey(survey, holder.getAdapterPosition());
                return true;
            }
            return false;
        });
    }

    @Override
    public int getItemCount() {
        return surveys.size();
    }

    static class SurveyViewHolder extends RecyclerView.ViewHolder {
        TextView nameText;
        TextView recoveredBadge;
        TextView dateText;
        TextView surveyIdText;
        TextView statsText;
        Button uploadButton;
        Button downloadKmlButton;
        Button downloadMetadataButton;

        SurveyViewHolder(View view) {
            super(view);
            nameText = view.findViewById(R.id.surveyName);
            recoveredBadge = view.findViewById(R.id.recoveredBadge);
            dateText = view.findViewById(R.id.surveyDate);
            surveyIdText = view.findViewById(R.id.surveyId);
            statsText = view.findViewById(R.id.surveyStats);
            uploadButton = view.findViewById(R.id.uploadButton);
            downloadKmlButton = view.findViewById(R.id.downloadKmlButton);
            downloadMetadataButton = view.findViewById(R.id.downloadMetadataButton);
        }
    }
} 