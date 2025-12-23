package com.example.vianovaandroid;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public class Survey {
    private String surveyId;
    private String surveyName;
    private Date startTime;
    private Date endTime;
    private List<Float> verticalAccelerations;
    private List<Float> horizontalAccelerations;
    private List<Float> speeds;
    private double totalDistance;
    private double startLatitude;
    private double startLongitude;
    private double endLatitude;
    private double endLongitude;
    private float averageSpeed;
    private float averageVerticalAcceleration;
    private float averageHorizontalAcceleration;

    public Survey(String surveyName) {
        Random random = new Random();
        this.surveyId = String.format(Locale.US, "%04d", 1000 + random.nextInt(9000));
        this.surveyName = surveyName;
        this.startTime = new Date();
        this.verticalAccelerations = new ArrayList<>();
        this.horizontalAccelerations = new ArrayList<>();
        this.speeds = new ArrayList<>();
    }

    public void addAccelerationReading(float verticalAccel, float horizontalAccel) {
        verticalAccelerations.add(verticalAccel);
        horizontalAccelerations.add(horizontalAccel);
    }

    public void addSpeedReading(float speed) {
        speeds.add(speed);
    }

    // Getters and setters
    public String getSurveyId() { return surveyId; }
    public void setSurveyId(String surveyId) { this.surveyId = surveyId; }

    public String getSurveyName() { return surveyName; }
    public void setSurveyName(String surveyName) { this.surveyName = surveyName; }

    public Date getStartTime() { return startTime; }
    public void setStartTime(Date startTime) { this.startTime = startTime; }

    public Date getEndTime() { return endTime; }
    public void setEndTime(Date endTime) { this.endTime = endTime; }

    public List<Float> getVerticalAccelerations() { return verticalAccelerations; }
    public void setVerticalAccelerations(List<Float> verticalAccelerations) { 
        this.verticalAccelerations = verticalAccelerations; 
    }

    public List<Float> getHorizontalAccelerations() { return horizontalAccelerations; }
    public void setHorizontalAccelerations(List<Float> horizontalAccelerations) { 
        this.horizontalAccelerations = horizontalAccelerations; 
    }

    public List<Float> getSpeeds() { return speeds; }
    public void setSpeeds(List<Float> speeds) { this.speeds = speeds; }

    public double getTotalDistance() { return totalDistance; }
    public void setTotalDistance(double totalDistance) { this.totalDistance = totalDistance; }

    public double getStartLatitude() { return startLatitude; }
    public void setStartLatitude(double startLatitude) { this.startLatitude = startLatitude; }

    public double getStartLongitude() { return startLongitude; }
    public void setStartLongitude(double startLongitude) { this.startLongitude = startLongitude; }

    public double getEndLatitude() { return endLatitude; }
    public void setEndLatitude(double endLatitude) { this.endLatitude = endLatitude; }

    public double getEndLongitude() { return endLongitude; }
    public void setEndLongitude(double endLongitude) { this.endLongitude = endLongitude; }

    public float getAverageSpeed() { return averageSpeed; }
    public void setAverageSpeed(float averageSpeed) { this.averageSpeed = averageSpeed; }

    public float getAverageVerticalAcceleration() { return averageVerticalAcceleration; }
    public void setAverageVerticalAcceleration(float averageVerticalAcceleration) { 
        this.averageVerticalAcceleration = averageVerticalAcceleration; 
    }

    public float getAverageHorizontalAcceleration() { return averageHorizontalAcceleration; }
    public void setAverageHorizontalAcceleration(float averageHorizontalAcceleration) { 
        this.averageHorizontalAcceleration = averageHorizontalAcceleration; 
    }
} 