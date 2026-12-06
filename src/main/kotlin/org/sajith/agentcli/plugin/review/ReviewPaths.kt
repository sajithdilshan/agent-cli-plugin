package org.sajith.agentcli.plugin.review

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile

/** Maps files to the project-relative paths stored in review JSON, and back. */
object ReviewPaths {
    /** Files larger than this can't be commented on (keeps anchoring and hashing cheap). */
    const val MAX_FILE_LENGTH = 5_000_000

    /** Project-relative path with '/' separators, or null if [file] is outside the project directory. */
    fun relativePath(
        project: Project,
        file: VirtualFile,
    ): String? {
        val basePath = project.basePath ?: return null
        val base = LocalFileSystem.getInstance().findFileByPath(basePath) ?: return null
        if (!file.isInLocalFileSystem || !VfsUtilCore.isAncestor(base, file, true)) return null
        return VfsUtilCore.getRelativePath(file, base, '/')
    }

    /** True if comments can be added to [file]: a text file inside the project, not too large. */
    fun isCommentable(
        project: Project,
        file: VirtualFile,
    ): Boolean {
        if (file.isDirectory || file.fileType.isBinary || file.length > MAX_FILE_LENGTH) return false
        val path = relativePath(project, file) ?: return false
        // Review files themselves are not commentable.
        return !path.startsWith(".agent-cli/")
    }

    /** Finds the file for a stored path without refreshing the VFS (no disk access on the EDT). */
    fun findFile(
        project: Project,
        relativePath: String,
    ): VirtualFile? {
        val basePath = project.basePath ?: return null
        return LocalFileSystem.getInstance().findFileByPath("$basePath/$relativePath")
    }
}
