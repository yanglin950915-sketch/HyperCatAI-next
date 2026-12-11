package com.hypercat.ai.rear;

interface IRearShellService {
    String runDiagnostic(String diagnosticId);
    void destroy() = 16777114;
}
