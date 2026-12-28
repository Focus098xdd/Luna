package io.github.focus098xdd.luna.system;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;

interface ICommandRunner {
    Bundle execute(String command) = 1;
    ParcelFileDescriptor stream(String command) = 2;
    void destroy() = 16777114;
}
