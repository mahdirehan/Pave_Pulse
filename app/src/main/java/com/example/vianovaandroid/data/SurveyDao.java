package com.example.vianovaandroid.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;
import java.util.List;

@Dao
public interface SurveyDao {
    @Insert
    long insert(Survey survey);

    @Update
    void update(Survey survey);

    @Query("SELECT * FROM surveys WHERE id = :id")
    Survey findById(String id);

    @Query("SELECT * FROM surveys ORDER BY startTime DESC")
    List<Survey> getAllSurveys();

    @Query("SELECT * FROM surveys WHERE isCompleted = 0")
    List<Survey> getIncompleteSurveys();

    @Query("DELETE FROM surveys")
    void deleteAllSurveys();

    @Query("DELETE FROM surveys WHERE id = :id")
    void deleteById(String id);
} 