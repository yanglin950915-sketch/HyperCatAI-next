package com.hypercat.ai.rear;

interface IRearShellService {
    String runDiagnostic(String diagnosticId) = 1;
    String runDiagnostics(String diagnosticIdsCsv) = 2;
    void destroy() = 16777114;
}
