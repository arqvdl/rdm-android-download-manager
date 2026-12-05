package com.rez.rdm;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/**
 * Runs in the Shizuku user-service process, i.e. as the ADB shell user (uid 2000).
 * That user holds MODIFY_PHONE_STATE (package com.android.shell), so
 * `svc data enable/disable` genuinely toggles mobile data without root.
 * Instantiated reflectively by the Shizuku server — keep the no-arg constructor.
 */
public class PrivService extends IPrivService.Stub {

    public PrivService() { }

    @Override
    public void destroy() { System.exit(0); }

    @Override
    public void exit() { destroy(); }

    @Override
    public String exec(String command) {
        Process p = null;
        try {
            p = new ProcessBuilder("sh", "-c", command)
                    .redirectErrorStream(true)
                    .start();
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                if (sb.length() < 4000) sb.append(line).append('\n');
            }
            if (!p.waitFor(15, TimeUnit.SECONDS)) {
                p.destroy();
                return "124\ntimeout";
            }
            return p.exitValue() + "\n" + sb.toString().trim();
        } catch (Exception e) {
            return "1\n" + e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            if (p != null) try { p.destroy(); } catch (Exception ignored) { }
        }
    }
}
