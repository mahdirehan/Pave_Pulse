package com.example.vianovaandroid.data;

import androidx.room.Entity;
import androidx.room.PrimaryKey;
import androidx.annotation.NonNull;
import java.util.Date;

@Entity(tableName = "surveys")
public class Survey {
    @PrimaryKey
    @NonNull
    public String id;
    
    public String name;
    public Date startTime;
    public Date endTime;
    public boolean isCompleted;
    public String videoPath;
    public String kmlPath;
    public double distance;
    public double averageSpeed;

    // Add getter methods
    @NonNull
    public String getSurveyId() {
        return id;
    }

    public String getSurveyName() {
        return name;
    }

    public long getTimestamp() {
        return startTime != null ? startTime.getTime() : 0;
    }

    public double getAverageSpeed() {
        return averageSpeed;
    }

    public String getVideoPath() {
        return videoPath;
    }

    // Add setter methods if needed
    public void setSurveyId(@NonNull String id) {
        this.id = id;
    }

    public void setSurveyName(String name) {
        this.name = name;
    }

    public void setTimestamp(long timestamp) {
        this.startTime = new Date(timestamp);
    }

    public void setAverageSpeed(double averageSpeed) {
        this.averageSpeed = averageSpeed;
    }

    public void setVideoPath(String videoPath) {
        this.videoPath = videoPath;
    }
} 