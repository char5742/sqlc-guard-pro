package com.autotroph.sqlcguard.ide

import com.autotroph.sqlcguard.core.SqlcLexer
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile

data class ProjectSnapshot(
    val files: Map<String, String>,
    val virtualFiles: Map<String, VirtualFile>,
    val isSqlcProject: Boolean,
)

object SqlcProjectScanner {

    private val EXCLUDED_DIRS = setOf(
        "node_modules",
        ".git",
        "vendor",
        "dist",
        "build",
        "out",
        ".idea",
        ".gradle",
        ".vscode",
        "target",
        ".next",
        ".cache",
        "bin",
    )

    private const val MAX_FILE_BYTES = 512L * 1024L
    private const val MAX_SCAN_FILES = 2000

    fun isRelevantFile(name: String): Boolean =
        SqlcLexer.isSqlFile(name) || SqlcLexer.isSqlcConfigFile(name)

    fun relativePath(rootDir: VirtualFile, file: VirtualFile): String? {
        val rel = VfsUtilCore.getRelativePath(file, rootDir, '/') ?: return null
        return SqlcLexer.normalizePath(rel)
    }

    fun isLikelySqlcProject(project: Project, activeFileName: String? = null, activeFileText: String? = null): Boolean {
        if (activeFileName != null && SqlcLexer.isSqlcConfigFile(activeFileName)) {
            return true
        }
        if (activeFileText != null && activeFileText.contains("-- name:", ignoreCase = true)) {
            return true
        }
        return ReadAction.compute<Boolean, Throwable> {
            val root = project.guessProjectDir() ?: return@compute false
            for (cfg in listOf("sqlc.yaml", "sqlc.yml", "sqlc.json")) {
                if (root.findChild(cfg) != null) return@compute true
            }
            false
        }
    }

    fun collectSnapshot(
        project: Project,
        overridePath: String? = null,
        overrideText: String? = null,
    ): ProjectSnapshot {
        return ReadAction.compute<ProjectSnapshot, Throwable> {
            val root = project.guessProjectDir()
                ?: return@compute ProjectSnapshot(emptyMap(), emptyMap(), isSqlcProject = false)

            val files = linkedMapOf<String, String>()
            val virtualFiles = linkedMapOf<String, VirtualFile>()
            var detectedSqlc = false
            var scannedCount = 0

            VfsUtilCore.iterateChildrenRecursively(
                root,
                { vf ->
                    if (vf.isDirectory) vf.name !in EXCLUDED_DIRS else true
                },
            ) { vf ->
                if (scannedCount >= MAX_SCAN_FILES) {
                    return@iterateChildrenRecursively false
                }
                if (!vf.isDirectory && vf.length <= MAX_FILE_BYTES && isRelevantFile(vf.name)) {
                    val rel = relativePath(root, vf)
                    if (rel != null) {
                        val content = if (overridePath != null && overrideText != null && rel == overridePath) {
                            overrideText
                        } else {
                            readFileText(vf)
                        }
                        if (content != null) {
                            if (SqlcLexer.isSqlcConfigFile(vf.name) ||
                                content.contains("-- name:", ignoreCase = true)
                            ) {
                                detectedSqlc = true
                            }
                            files[rel] = content
                            virtualFiles[rel] = vf
                            scannedCount++
                        }
                    }
                }
                true
            }

            if (overridePath != null && overrideText != null && overridePath !in files) {
                files[overridePath] = overrideText
                if (SqlcLexer.isSqlcConfigFile(overridePath) ||
                    overrideText.contains("-- name:", ignoreCase = true)
                ) {
                    detectedSqlc = true
                }
            }

            ProjectSnapshot(
                files = files,
                virtualFiles = virtualFiles,
                isSqlcProject = detectedSqlc,
            )
        }
    }

    private fun readFileText(vf: VirtualFile): String? {
        val cachedDoc = FileDocumentManager.getInstance().getCachedDocument(vf)
        if (cachedDoc != null) {
            return cachedDoc.text
        }
        return runCatching { VfsUtilCore.loadText(vf) }.getOrNull()
    }
}
