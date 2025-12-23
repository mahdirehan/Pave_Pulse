package com.example.vianovaandroid.data;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.room.TypeConverters;

import java.util.concurrent.Executors;

@Database(entities = {Survey.class}, version = 1, exportSchema = false)
@TypeConverters({DateConverter.class})
public abstract class SurveyDatabase extends RoomDatabase {
    private static volatile SurveyDatabase INSTANCE;
    
    public abstract SurveyDao surveyDao();
    
    public static SurveyDatabase getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (SurveyDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(
                        context.getApplicationContext(),
                        SurveyDatabase.class,
                        "survey_database"
                    ).build();
                }
            }
        }
        return INSTANCE;
    }

    public static void destroyInstance() {
        INSTANCE = null;
    }
} 