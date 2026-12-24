package io.github.focus098xdd.luna.system;

import android.os.Bundle;

interface ICommandRunner {
    Bundle execute(String command) = 1;
    void destroy() = 16777114;
}
