package com.example.vianovaandroid.ui.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.vianovaandroid.R;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

/**
 * Cloud eIRI / Web UI server URL and internal API key.
 * Prefs file must match {@code WebUiInternalClient}: {@code web_ui_server_prefs}.
 */
public class CloudUploadSettingsFragment extends BaseSettingsFragment {

    private static final String PREFS_WEB_UI_SERVER = "web_ui_server_prefs";
    private static final String KEY_WEB_UI_SERVER_URL = "web_ui_server_url";
    private static final String KEY_INTERNAL_API_KEY = "internal_api_key";
    private static final String DEFAULT_WEB_UI_SERVER_URL = "http://10.0.2.2:3001";

    private TextInputEditText editWebUiServerUrl;
    private TextInputEditText editWebUiInternalApiKey;

    public static CloudUploadSettingsFragment newInstance() {
        return new CloudUploadSettingsFragment();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings_cloud_upload, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        editWebUiServerUrl = view.findViewById(R.id.editWebUiServerUrl);
        editWebUiInternalApiKey = view.findViewById(R.id.editWebUiInternalApiKey);
        MaterialButton saveButton = view.findViewById(R.id.buttonSaveWebUiServerSettings);

        SharedPreferences prefs = requireContext().getSharedPreferences(
                PREFS_WEB_UI_SERVER, Context.MODE_PRIVATE);
        editWebUiServerUrl.setText(prefs.getString(KEY_WEB_UI_SERVER_URL, DEFAULT_WEB_UI_SERVER_URL));
        editWebUiInternalApiKey.setText(prefs.getString(KEY_INTERNAL_API_KEY, ""));

        saveButton.setOnClickListener(v -> {
            SharedPreferences.Editor editor = prefs.edit();
            String url = editWebUiServerUrl.getText() != null
                    ? editWebUiServerUrl.getText().toString().trim()
                    : DEFAULT_WEB_UI_SERVER_URL;
            editor.putString(KEY_WEB_UI_SERVER_URL,
                    url.isEmpty() ? DEFAULT_WEB_UI_SERVER_URL : url);
            String key = editWebUiInternalApiKey.getText() != null
                    ? editWebUiInternalApiKey.getText().toString().trim()
                    : "";
            editor.putString(KEY_INTERNAL_API_KEY, key);
            editor.apply();
            Toast.makeText(requireContext(), R.string.web_ui_server_saved, Toast.LENGTH_SHORT).show();
        });
    }
}
