package net.kdt.pojavlaunch.fragments;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.R;

public class ProfileTypeSelectFragment extends Fragment {
    public static final String TAG = "ProfileTypeSelectFragment";
    public ProfileTypeSelectFragment() {
        super(R.layout.fragment_profile_type);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        /* NewClient: создание произвольных профилей/версий и установка отдельных
           модлоадеров (OptiFine/Forge/Fabric/Quilt/BTA/модпаки) недоступны —
           существует только единый клиент NewClient. */
        view.findViewById(R.id.vanilla_profile).setOnClickListener(v -> block());
        view.findViewById(R.id.optifine_profile).setOnClickListener(v -> block());
        view.findViewById(R.id.modded_profile_fabric).setOnClickListener(v -> block());
        view.findViewById(R.id.modded_profile_forge).setOnClickListener(v -> block());
        view.findViewById(R.id.modded_profile_modpack).setOnClickListener(v -> block());
        view.findViewById(R.id.modded_profile_quilt).setOnClickListener(v -> block());
        view.findViewById(R.id.modded_profile_bta).setOnClickListener(v -> block());
    }

    private void block() {
        Toast.makeText(requireContext(), R.string.nc_only_client_download, Toast.LENGTH_LONG).show();
    }
}
