package com.autotroph.sqlcguard.ide

import com.autotroph.sqlcguard.core.Severity
import com.autotroph.sqlcguard.core.SqlcAnalyzer
import com.autotroph.sqlcguard.core.SqlcDiagnostic
import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.ExternalAnnotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.util.text.StringUtil
import com.intellij.psi.PsiFile

data class SqlcAnnotationInput(
    val targetRelPath: String,
    val files: Map<String, String>,
)

/**
 * Real-time editor annotator for sqlc .sql, sqlc.yaml, sqlc.yml, and sqlc.json files.
 * Uses only standard IntelliJ Platform APIs so it works across GoLand, IntelliJ IDEA, WebStorm, DataGrip, etc.
 */
class SqlcExternalAnnotator : ExternalAnnotator<SqlcAnnotationInput, List<SqlcDiagnostic>>(), DumbAware {

    override fun collectInformation(file: PsiFile): SqlcAnnotationInput? {
        return collectInternal(file, file.text)
    }

    override fun collectInformation(file: PsiFile, editor: Editor, hasErrors: Boolean): SqlcAnnotationInput? {
        return collectInternal(file, editor.document.text)
    }

    private fun collectInternal(file: PsiFile, liveText: String): SqlcAnnotationInput? {
        val vf = file.virtualFile ?: return null
        if (!SqlcProjectScanner.isRelevantFile(vf.name)) return null

        val project = file.project
        if (project.isDisposed) return null
        if (!SqlcProjectScanner.isLikelySqlcProject(project, vf.name, liveText)) return null

        val rootDir = project.guessProjectDir() ?: return null
        val relPath = SqlcProjectScanner.relativePath(rootDir, vf) ?: return null

        val snapshot = SqlcProjectScanner.collectSnapshot(
            project = project,
            overridePath = relPath,
            overrideText = liveText,
        )
        if (!snapshot.isSqlcProject) return null

        return SqlcAnnotationInput(
            targetRelPath = relPath,
            files = snapshot.files,
        )
    }

    override fun doAnnotate(collectedInfo: SqlcAnnotationInput?): List<SqlcDiagnostic> {
        if (collectedInfo == null) return emptyList()
        return SqlcAnalyzer.analyze(collectedInfo.files)
            .filter { it.filePath == collectedInfo.targetRelPath }
    }

    override fun apply(file: PsiFile, annotationResult: List<SqlcDiagnostic>?, holder: AnnotationHolder) {
        if (annotationResult.isNullOrEmpty()) return
        val maxLen = file.textLength
        if (maxLen <= 0) return

        for (diag in annotationResult) {
            val start = diag.span.startOffset.coerceIn(0, maxLen - 1)
            val end = diag.span.endOffset.coerceIn(start + 1, maxLen)
            val range = TextRange(start, end)
            val severity = when (diag.severity) {
                Severity.ERROR -> HighlightSeverity.ERROR
                Severity.WARNING -> HighlightSeverity.WARNING
                Severity.WEAK_WARNING -> HighlightSeverity.WEAK_WARNING
            }
            val shortMsg = "[${diag.ruleId.code}] ${diag.message}"
            val tooltipHtml = buildString {
                append("<html><b>sqlc Guard Pro — ")
                append(StringUtil.escapeXmlEntities(diag.ruleId.code))
                append(": ")
                append(StringUtil.escapeXmlEntities(diag.ruleId.title))
                append("</b><br/>")
                append(StringUtil.escapeXmlEntities(diag.message))
                append("</html>")
            }

            holder.newAnnotation(severity, shortMsg)
                .range(range)
                .tooltip(tooltipHtml)
                .create()
        }
    }
}
