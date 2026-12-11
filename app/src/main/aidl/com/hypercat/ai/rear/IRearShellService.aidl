package com.hypercat.ai.rear;

interface IRearShellService {
    String runDiagnostic(String diagnosticId) = 1;
    void destroy() = 16777114;
}
