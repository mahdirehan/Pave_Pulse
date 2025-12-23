package com.example.vianovaandroid.ui.uploads;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.data.Survey;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * SurveyCardAdapter - RecyclerView adapter for survey cards.
 * Matches the React ManageUploadsScreen card design.
 */
public class SurveyCardAdapter extends RecyclerView.Adapter<SurveyCardAdapter.SurveyViewHolder> {

    private List<Survey> surveys = new ArrayList<>();
    private OnSurveyActionListener listener;
    private SimpleDateFormat dateFormat = new SimpleDateFormat("MMM dd, yyyy", Locale.US);

    public interface OnSurveyActionListener {
        void onRetryClicked(Survey survey);
        void onDeleteClicked(Survey survey);
        void onSurveyClicked(Survey survey);
    }

    public SurveyCardAdapter(OnSurveyActionListener listener) {
        this.listener = listener;
    }

    public void setSurveys(List<Survey> surveys) {
        this.surveys = surveys != null ? surveys : new ArrayList<>();
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public SurveyViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_survey_card, parent, false);
        return new SurveyViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull SurveyViewHolder holder, int position) {
        Survey survey = surveys.get(position);
        holder.bind(survey);
    }

    @Override
    public int getItemCount() {
        return surveys.size();
    }

    class SurveyViewHolder extends RecyclerView.ViewHolder {
        private TextView textSurveyName;
        private TextView textStatus;
        private TextView textDate;
        private TextView textDistance;
        private TextView textDataPoints;
        private TextView textAvgIri;
        private ImageButton buttonRetry;
        private ImageButton buttonDelete;

        SurveyViewHolder(@NonNull View itemView) {
            super(itemView);
            textSurveyName = itemView.findViewById(R.id.textSurveyName);
            textStatus = itemView.findViewById(R.id.textStatus);
            textDate = itemView.findViewById(R.id.textDate);
            textDistance = itemView.findViewById(R.id.textDistance);
            textDataPoints = itemView.findViewById(R.id.textDataPoints);
            textAvgIri = itemView.findViewById(R.id.textAvgIri);
            buttonRetry = itemView.findViewById(R.id.buttonRetry);
            buttonDelete = itemView.findViewById(R.id.buttonDelete);
        }

        void bind(Survey survey) {
            // Survey name
            textSurveyName.setText(survey.name != null ? survey.name : "Unnamed Survey");

            // Date
            if (survey.startTime != null) {
                textDate.setText(dateFormat.format(survey.startTime));
            } else {
                textDate.setText("Unknown date");
            }

            // Distance
            textDistance.setText(String.format(Locale.US, "%.2f km", survey.distance));

            // Data points (placeholder - would need to be stored in Survey)
            textDataPoints.setText("--");

            // Avg IRI (placeholder - would need to be stored in Survey)
            textAvgIri.setText("--");

            // Status badge
            updateStatusBadge(survey.isCompleted);

            // Click listeners
            itemView.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onSurveyClicked(survey);
                }
            });

            buttonRetry.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onRetryClicked(survey);
                }
            });

            buttonDelete.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onDeleteClicked(survey);
                }
            });

            // Hide retry button if already uploaded
            buttonRetry.setVisibility(survey.isCompleted ? View.GONE : View.VISIBLE);
        }

        private void updateStatusBadge(boolean isUploaded) {
            int colorRes;
            String statusText;

            if (isUploaded) {
                colorRes = R.color.status_success;
                statusText = "Uploaded";
            } else {
                colorRes = R.color.action_warning;
                statusText = "Pending";
            }

            textStatus.setText(statusText);

            // Update background color
            GradientDrawable background = new GradientDrawable();
            background.setColor(ContextCompat.getColor(itemView.getContext(), colorRes));
            background.setCornerRadius(12 * itemView.getContext().getResources().getDisplayMetrics().density);
            textStatus.setBackground(background);
        }
    }
}

