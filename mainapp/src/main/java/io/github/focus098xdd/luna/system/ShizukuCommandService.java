package io.github.focus098xdd.luna.system;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import androidx.annotation.Keep;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Runs Luna's existing privileged shell commands in Shizuku's shell or root user service. */
@Keep
public final class ShizukuCommandService extends ICommandRunner.Stub {
    public ShizukuCommandService() { }

    @Override public Bundle execute(String command) throws RemoteException {
        Bundle result = new Bundle();
        StringBuilder output = new StringBuilder();
        boolean success = false;
        try {
            Process process = new ProcessBuilder("sh", "-c", command)
                    .redirectErrorStream(true)
                    .start();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) output.append(line).append('\n');
            }
            success = process.waitFor() == 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            output.append(e.getMessage());
        } catch (Exception e) {
            output.append(e.getMessage());
        }
        result.putBoolean("success", success);
        result.putString("output", output.toString());
        return result;
    }

    /** What the command writes, while it writes it. It ends by itself once nobody reads that any more. */
    @Override public ParcelFileDescriptor stream(String command) throws RemoteException {
        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            try (ParcelFileDescriptor end = pipe[1]) {
                new ProcessBuilder("sh", "-c", command)
                        .redirectErrorStream(true)
                        .redirectOutput(new File("/proc/self/fd/" + end.getFd()))
                        .start();
            } catch (IOException e) {
                pipe[0].close();
                throw e;
            }
            return pipe[0];
        } catch (IOException e) {
            throw new RemoteException(e.getMessage());
        }
    }

    @Override public void destroy() {
        System.exit(0);
    }
}
