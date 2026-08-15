package com.example.vianovaandroid;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.vianovaandroid.telemetry.ErrorEntry;
import com.example.vianovaandroid.telemetry.ErrorKind;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class ErrorLogAdapter extends RecyclerView.Adapter<ErrorLogAdapter.ViewHolder> {

    public interface OnErrorClickListener {
        void onErrorClick(ErrorEntry entry);
    }

    private final List<ErrorEntry> entries = new ArrayList<>();
    private final OnErrorClickListener listener;
    private final SimpleDateFormat displayFormat =
            new SimpleDateFormat("MMM dd, yyyy HH:mm:ss", Locale.getDefault());
    private final SimpleDateFormat isoFormat;

    public ErrorLogAdapter(OnErrorClickListener listener) {
        this.listener = listener;
        isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
    }

    public void setEntries(@NonNull List<ErrorEntry> newEntries) {
        entries.clear();
        entries.addAll(newEntries);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_error_log, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        ErrorEntry entry = entries.get(position);
        holder.bind(entry);
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    class ViewHolder extends RecyclerView.ViewHolder {
        private final TextView timestamp;
        private final TextView kindBadge;
        private final TextView context;
        private final TextView summary;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            timestamp = itemView.findViewById(R.id.errorTimestamp);
            kindBadge = itemView.findViewById(R.id.errorKindBadge);
            context = itemView.findViewById(R.id.errorContext);
            summary = itemView.findViewById(R.id.errorSummary);
        }

        void bind(ErrorEntry entry) {
            timestamp.setText(formatTimestamp(entry.timestamp));
            kindBadge.setText(kindLabel(entry.kind));
            kindBadge.setBackgroundColor(kindColor(entry.kind));

            if (entry.duringSurvey) {
                String surveyLabel = entry.surveyName != null ? entry.surveyName : entry.surveyId;
                context.setText(itemView.getContext().getString(
                        R.string.error_log_context_survey, surveyLabel != null ? surveyLabel : ""));
            } else {
                context.setText(R.string.error_log_context_app);
            }

            summary.setText(entry.summaryLine());
            itemView.setOnClickListener(v -> {
                if (listener != null) listener.onErrorClick(entry);
            });
        }

        private String formatTimestamp(String iso) {
            try {
                Date date = isoFormat.parse(iso);
                if (date != null) {
                    return displayFormat.format(date);
                }
            } catch (ParseException ignored) {
                // fall through
            }
            return iso;
        }

        private String kindLabel(ErrorKind kind) {
            switch (kind) {
                case CRASH:
                    return itemView.getContext().getString(R.string.error_kind_crash);
                case WARNING:
                    return itemView.getContext().getString(R.string.error_kind_warning);
                case ERROR:
                default:
                    return itemView.getContext().getString(R.string.error_kind_error);
            }
        }

        private int kindColor(ErrorKind kind) {
            switch (kind) {
                case CRASH:
                    return Color.parseColor("#D32F2F");
                case WARNING:
                    return Color.parseColor("#F57C00");
                case ERROR:
                default:
                    return Color.parseColor("#1976D2");
            }
        }
    }
}
