package com.rez.rdm;

// User service that runs inside the Shizuku-spawned process (shell uid 2000).
// exec() runs a shell command and returns: "<exitCode>\n<combined output>".
interface IPrivService {
    void destroy() = 16777114;
    void exit() = 2;
    String exec(String command) = 1;
}
