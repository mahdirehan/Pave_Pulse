package com.example.vianovaandroid.data;

public class GpsPoint {
    private double latitude;
    private double longitude;
    private double altitude;
    private long timestamp;

    public GpsPoint(double latitude, double longitude, double altitude, long timestamp) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitude = altitude;
        this.timestamp = timestamp;
    }

    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
    public double getAltitude() { return altitude; }
    public long getTimestamp() { return timestamp; }
} 