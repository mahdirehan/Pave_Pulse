package com.example.vianovaandroid;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;

/**
 * SplashActivity - Splash screen matching React SplashScreen design.
 * Shows app logo and transitions to main activity.
 */
public class SplashActivity extends AppCompatActivity {

    private static final int SPLASH_DURATION = 2000; // 2 seconds

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        // Animate logo
        ImageView logo = findViewById(R.id.imageLogo);
        animateLogo(logo);

        // Navigate after delay
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            navigateToMain();
        }, SPLASH_DURATION);
    }

    private void animateLogo(ImageView logo) {
        // Fade in animation
        AlphaAnimation fadeIn = new AlphaAnimation(0f, 1f);
        fadeIn.setDuration(800);
        fadeIn.setFillAfter(true);
        logo.startAnimation(fadeIn);
    }

    private void navigateToMain() {
        // Check if user has completed onboarding
        SharedPreferences prefs = getSharedPreferences("paveagent_prefs", MODE_PRIVATE);
        boolean hasOnboarded = prefs.getBoolean("has_onboarded", false);

        Intent intent;
        if (hasOnboarded) {
            // Go directly to new main activity
            intent = new Intent(this, MainActivity.class);
        } else {
            // Go to onboarding (or main for now - onboarding can be added later)
            intent = new Intent(this, MainActivity.class);
            // Mark as onboarded for now
            prefs.edit().putBoolean("has_onboarded", true).apply();
        }

        startActivity(intent);
        
        // Fade out transition
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        
        finish();
    }
}

