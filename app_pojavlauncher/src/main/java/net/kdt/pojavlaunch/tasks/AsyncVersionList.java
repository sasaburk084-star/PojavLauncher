package net.kdt.pojavlaunch.tasks;

import static net.kdt.pojavlaunch.PojavApplication.sExecutorService;
import static net.kdt.pojavlaunch.utils.DownloadUtils.downloadString;

import android.util.Log;

import androidx.annotation.Nullable;

import com.google.gson.JsonIOException;
import com.google.gson.JsonSyntaxException;
import com.google.gson.stream.JsonReader;

import net.kdt.pojavlaunch.JMinecraftVersionList;
import net.kdt.pojavlaunch.NewClientSetup;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Class getting the version list, and that's all really.
 *
 * <p>NewClient: лаунчер позволяет скачать только единый клиент, поэтому
 * список версий жёстко фильтруется до версий, необходимых клиенту —
 * базовой Minecraft (см. {@link NewClientSetup#BASE_VERSION_ID}) и Fabric-версии
 * клиента ({@link NewClientSetup#FABRIC_VERSION_ID}). Любые другие версии в UI
 * не попадут.</p>
 */
public class AsyncVersionList {

    /** Alternate location for the version manifest, used if the configured repository fails. */
    private static final String FALLBACK_VERSION_MANIFEST_URL =
            "https://launchermeta.mojang.com/mc/game/version_manifest_v2.json";

    /** Единственные допустимые версии: база клиента и его Fabric-обёртка. */
    private static final Set<String> ALLOWED_VERSION_IDS = new HashSet<>(Arrays.asList(
            NewClientSetup.FABRIC_VERSION_ID,
            NewClientSetup.BASE_VERSION_ID
    ));

    public void getVersionList(@Nullable VersionDoneListener listener, boolean secondPass){
        sExecutorService.execute(() -> {
            File versionFile = new File(Tools.DIR_DATA + "/version_list.json");
            JMinecraftVersionList versionList = null;
            try{
                if(!versionFile.exists() || (System.currentTimeMillis() > versionFile.lastModified() + 86400000 )){
                    versionList = downloadVersionList(LauncherPreferences.PREF_VERSION_REPOS);
                }
            }catch (Exception e){
                Log.e("AsyncVersionList", "Refreshing version list failed :" + e);
                e.printStackTrace();
            }

            // Fallback when no network or not needed
            if (versionList == null) {
                try {
                    versionList = Tools.GLOBAL_GSON.fromJson(new JsonReader(new FileReader(versionFile)), JMinecraftVersionList.class);
                } catch (FileNotFoundException e) {
                    e.printStackTrace();
                } catch (JsonIOException | JsonSyntaxException e) {
                    e.printStackTrace();
                    versionFile.delete();
                    if(!secondPass)
                        getVersionList(listener, true);
                }
            }

            /* NewClient: отдаём только версии, нужные единому клиенту. */
            versionList = restrictToClient(versionList);

            if(listener != null)
                listener.onVersionDone(versionList);
        });
    }

    /** Оставить в списке только версии, допустимые для NewClient-клиента. */
    private JMinecraftVersionList restrictToClient(JMinecraftVersionList list) {
        if (list == null || list.versions == null) return list;
        ArrayList<JMinecraftVersionList.Version> kept = new ArrayList<>();
        for (JMinecraftVersionList.Version version : list.versions) {
            if (version != null && version.id != null && ALLOWED_VERSION_IDS.contains(version.id)) {
                kept.add(version);
            }
        }
        list.versions = kept.toArray(new JMinecraftVersionList.Version[0]);
        return list;
    }


    @SuppressWarnings("SameParameterValue")
    private JMinecraftVersionList downloadVersionList(String mirror){
        JMinecraftVersionList list = tryDownloadVersionList(mirror);
        if(list == null && !FALLBACK_VERSION_MANIFEST_URL.equals(mirror)) {
            Log.w("AsyncVersionList", "Primary version list download failed, retrying with fallback URL");
            list = tryDownloadVersionList(FALLBACK_VERSION_MANIFEST_URL);
        }
        return list;
    }

    private JMinecraftVersionList tryDownloadVersionList(String url){
        try{
            Log.i("ExtVL", "Syncing to external: " + url);
            String jsonString = downloadString(url);
            JMinecraftVersionList list = Tools.GLOBAL_GSON.fromJson(jsonString, JMinecraftVersionList.class);
            if(list == null || list.versions == null || list.versions.length == 0) {
                Log.w("ExtVL", "Version list from " + url + " is empty or malformed");
                return null;
            }
            Log.i("ExtVL","Downloaded the version list, len=" + list.versions.length);

            // Then save the version list
            //TODO make it not save at times ?
            FileOutputStream fos = new FileOutputStream(Tools.DIR_DATA + "/version_list.json");
            fos.write(jsonString.getBytes());
            fos.close();

            return list;
        }catch (IOException | JsonSyntaxException | JsonIOException e){
            Log.e("AsyncVersionList", "Failed to download version list from " + url + " : " + e);
        }
        return null;
    }

    /** Basic listener, acting as a callback */
    public interface VersionDoneListener{
        void onVersionDone(JMinecraftVersionList versions);
    }

}
