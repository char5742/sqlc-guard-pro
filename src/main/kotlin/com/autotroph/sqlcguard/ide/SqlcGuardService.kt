package com.autotroph.sqlcguard.ide

import com.autotroph.sqlcguard.core.Severity
import com.autotroph.sqlcguard.core.SqlcAnalyzer
import com.autotroph.sqlcguard.core.SqlcDiagnostic
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindowManager
import java.util.concurrent.CopyOnWriteArrayList

data class ProjectScanResult(
    val diagnostics: List<SqlcDiagnostic>,
    val virtualFiles: Map<String, VirtualFile>,
    val scannedFileCount: Int,
    val isSqlcProject: Boolean,
    val elapsedMs: Long,
)

@Service(Service.Level.PROJECT)
class SqlcGuardService(private val project: Project) {

    @Volatile
    var lastResult: ProjectScanResult? = null
        private set

    private val listeners = CopyOnWriteArrayList<(ProjectScanResult) -> Unit>()

    fun addListener(listener: (ProjectScanResult) -> Unit) {
        listeners.add(listener)
        lastResult?.let(listener)
    }

    fun removeListener(listener: (ProjectScanResult) -> Unit) {
        listeners.remove(listener)
    }

    fun runProjectScan(activateToolWindow: Boolean = false, showNotification: Boolean = false) {
        ProgressManager.getInstance().run(
            object : Task.Backgroundable(project, "sqlc Guard: Scanning Queries & Schema", true) {
                override fun run(indicator: ProgressIndicator) {
                    indicator.isIndeterminate = true
                    indicator.text = "Collecting sqlc.yaml, query, and SQL migration files..."
                    val t0 = System.currentTimeMillis()
                    val snapshot = SqlcProjectScanner.collectSnapshot(project)
                    indicator.text = "Running SQLC001–SQLC008 static analysis (${snapshot.files.size} files)..."
                    val diagnostics = if (snapshot.files.isNotEmpty()) {
                        SqlcAnalyzer.analyze(snapshot.files)
                    } else {
                        emptyList()
                    }
                    val result = ProjectScanResult(
                        diagnostics = diagnostics,
                        virtualFiles = snapshot.virtualFiles,
                        scannedFileCount = snapshot.files.size,
                        isSqlcProject = snapshot.isSqlcProject,
                        elapsedMs = System.currentTimeMillis() - t0,
                    )
                    lastResult = result

                    ApplicationManager.getApplication().invokeLater {
                        if (project.isDisposed) return@invokeLater
                        for (listener in listeners) {
                            listener(result)
                        }
                        if (activateToolWindow) {
                            ToolWindowManager.getInstance(project)
                                .getToolWindow("sqlc Guard")
                                ?.activate(null)
                        }
                        if (showNotification) {
                            notifySummary(result)
                        }
                    }
                }
            }
        )
    }

    private fun notifySummary(result: ProjectScanResult) {
        val errors = result.diagnostics.count { it.severity == Severity.ERROR }
        val warnings = result.diagnostics.count { it.severity != Severity.ERROR }
        val (type, text) = when {
            result.diagnostics.isEmpty() -> NotificationType.INFORMATION to
                "No sqlc issues found across ${result.scannedFileCount} files (${result.elapsedMs} ms)."
            errors > 0 -> NotificationType.ERROR to
                "Found $errors error(s) and $warnings warning(s) across ${result.scannedFileCount} files (${result.elapsedMs} ms)."
            else -> NotificationType.WARNING to
                "Found $warnings warning(s) across ${result.scannedFileCount} files (${result.elapsedMs} ms)."
        }

        NotificationGroupManager.getInstance()
            .getNotificationGroup("sqlc Guard")
            .createNotification("sqlc Guard Pro", text, type)
            .notify(project)
    }

    companion object {
        fun getInstance(project: Project): SqlcGuardService = project.service()
    }
}
