package io.github.focus098xdd.luna.system;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.json.JSONArray;
import org.json.JSONException;
import org.junit.Test;

public class UpdaterTest {
    private static final String SHA = "59740f11b28c8052d81d85c957dc60d4c81f22c204653500df41878adde47ff9";

    private static String release(String version, String url, String digest) {
        return "{'tag_name':'dev-" + version + "','prerelease':true,'draft':false,'assets':[{'name':'Luna-" + version
                + ".apk','size':5,'digest':" + digest + ",'browser_download_url':'" + url + "'}]}";
    }

    private static String good(String version) {
        return release(version, "https://github.com/Focus098xdd/Luna/releases/download/dev-" + version + "/Luna-" + version + ".apk",
                "'sha256:" + SHA + "'");
    }

    private static Updater.Release newest(String installed, String... releases) throws JSONException {
        return Updater.newest(new JSONArray("[" + String.join(",", releases) + "]"), installed);
    }

    @Test public void takesTheNewestOneInAnyOrder() throws JSONException {
        Updater.Release found = newest("2026.12.28.1304", good("2026.12.31.0900"), good("2027.01.02.1000"), good("2026.12.27.1632"));
        assertEquals("2027.01.02.1000", found.version);
        assertEquals(SHA, found.sha256);
        assertEquals(5, found.size);
    }

    @Test public void neverGoesBackOrInstallsTheSame() throws JSONException {
        assertNull(newest("2026.12.28.1304", good("2026.12.28.1304"), good("2026.12.27.1632")));
        assertNull(newest("2026.12.28.1304"));
    }

    @Test public void skipsWhatItCannotTrust() throws JSONException {
        String version = "2027.01.02.1000";
        assertNull(newest("2026.12.28.1304", release(version, "https://example.com/Luna-" + version + ".apk", "'sha256:" + SHA + "'")));
        assertNull(newest("2026.12.28.1304", good(version).replace("'sha256:" + SHA + "'", "null")));
        assertNull(newest("2026.12.28.1304", good(version).replace("dev-" + version + "'", "dev-latest'")));
    }
}
