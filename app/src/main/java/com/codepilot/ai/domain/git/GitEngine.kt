package com.codepilot.ai.domain.git

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.Ref
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Git operations for the Phase 3 Git tab, backed by JGit (pure Java — no `git`
 * binary is assumed or packaged, which is what makes this viable on stock
 * ARM32 Android). Every operation is confined to an existing project directory.
 *
 * Security posture:
 *  - HTTPS credentials come from the encrypted [com.codepilot.ai.data.security.ApiKeyStore]
 *    at call time; tokens are never written to logs, status messages or exceptions
 *    (messages are token-sanitised before leaving this class).
 *  - Commits refuse to include secret-looking files (.env, *.key, *.pem, …).
 *  - Nothing commits automatically: the UI shows the staged set first and the
 *    user explicitly confirms.
 *
 * HONEST STATUS: implemented against the JGit 6.8 API but NOT yet compiled or
 * run (no JDK in the build sandbox). Treat as experimental until `./gradlew` runs.
 */
class GitEngine {

    class GitException(message: String) : Exception(message)

    data class StatusInfo(
        val isRepository: Boolean,
        val currentBranch: String?,
        val added: List<String> = emptyList(),
        val changed: List<String> = emptyList(),
        val modified: List<String> = emptyList(),
        val removed: List<String> = emptyList(),
        val missing: List<String> = emptyList(),
        val untracked: List<String> = emptyList(),
        val conflicting: List<String> = emptyList(),
        val remoteUrl: String? = null
    ) {
        val stagedPaths: List<String> get() = (added + changed + removed).distinct().sorted()
        val unstagedPaths: List<String> get() = (modified + missing).distinct().sorted()
        val isClean: Boolean
            get() = added.isEmpty() && changed.isEmpty() && modified.isEmpty() &&
                removed.isEmpty() && missing.isEmpty() && untracked.isEmpty() && conflicting.isEmpty()
        val hasConflicts: Boolean get() = conflicting.isNotEmpty()
    }

    data class BranchInfo(val name: String, val isCurrent: Boolean, val isRemote: Boolean)

    data class CommitInfo(
        val hash: String,
        val shortHash: String,
        val message: String,
        val authorName: String,
        val authorEmail: String,
        val timeMillis: Long
    )

    private fun sanitize(message: String, token: String?): String =
        if (token.isNullOrBlank()) message else message.replace(token, "***")

    private fun credentials(token: String?): UsernamePasswordCredentialsProvider? =
        if (token.isNullOrBlank()) null else UsernamePasswordCredentialsProvider("token", token)

    fun discoverRepository(startDir: File): File? {
        var dir: File? = startDir.canonicalFile
        while (dir != null) {
            if (File(dir, ".git").exists()) return dir
            dir = dir.parentFile
        }
        return null
    }

    suspend fun isRepository(root: File): Boolean = withContext(Dispatchers.IO) {
        discoverRepository(root) != null
    }

    suspend fun init(root: File): String = withContext(Dispatchers.IO) {
        try {
            Git.init().setDirectory(root).call().close()
            "Initialized Git repository in ${root.name}"
        } catch (e: Exception) {
            throw GitException("Could not init repository: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    suspend fun clone(url: String, destDir: File, token: String?): String = withContext(Dispatchers.IO) {
        require(url.isNotBlank()) { "Clone URL must not be blank" }
        if (destDir.exists() && (destDir.listFiles()?.isNotEmpty() == true)) {
            throw GitException("Destination folder is not empty: ${destDir.name}")
        }
        try {
            destDir.parentFile?.mkdirs()
            val command = Git.cloneRepository().setURI(url).setDirectory(destDir)
            credentials(token)?.let { command.setCredentialsProvider(it) }
            command.call().close()
            "Cloned into ${destDir.name}"
        } catch (e: Exception) {
            throw GitException(sanitize("Clone failed: ${e.message ?: e.javaClass.simpleName}", token))
        }
    }

    suspend fun status(root: File): StatusInfo = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root)
            ?: return@withContext StatusInfo(isRepository = false, currentBranch = null)
        Git.open(repoDir).use { git ->
            val repo = git.repository
            val s = git.status().call()
            StatusInfo(
                isRepository = true,
                currentBranch = repo.branch,
                added = s.added.sorted(),
                changed = s.changed.sorted(),
                modified = s.modified.sorted(),
                removed = s.removed.sorted(),
                missing = s.missing.sorted(),
                untracked = s.untracked.sorted(),
                conflicting = s.conflicting.sorted(),
                remoteUrl = repo.config.getString("remote", "origin", "url")
            )
        }
    }

    suspend fun currentBranch(root: File): String? = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root) ?: return@withContext null
        Git.open(repoDir).use { it.repository.branch }
    }

    /**
     * Unified diff for one path. [staged] diffs index-vs-HEAD; otherwise
     * working-tree-vs-index. Untracked files show their (capped) contents.
     */
    suspend fun diffFile(root: File, path: String, staged: Boolean): String = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root)
            ?: throw GitException("No Git repository found at or above ${root.name}")
        Git.open(repoDir).use { git ->
            val repoRel = relativeToRepo(repoDir, root, path)
            val out = ByteArrayOutputStream()
            val formatter = DiffFormatter(out)
            formatter.setRepository(git.repository)
            formatter.setContext(3)
            val entries = git.diff().setCached(staged).call()
                .filter { it.newPath == repoRel || it.oldPath == repoRel }
            entries.forEach { formatter.format(it) }
            formatter.flush()
            val text = out.toString("UTF-8")
            if (text.isNotBlank()) return@withContext text
            // Untracked (or staged-added already covered above): show contents.
            val file = File(root, path)
            val status = git.status().call()
            if (repoRel in status.untracked && file.isFile && file.length() <= 64 * 1024) {
                "Untracked file (not yet added to Git):\n" + file.readText(Charsets.UTF_8).take(8000)
            } else {
                "(no diff for $path)"
            }
        }
    }

    private fun relativeToRepo(repoDir: File, root: File, path: String): String {
        val rootCanonical = root.canonicalFile
        val repoCanonical = repoDir.canonicalFile
        val prefix = if (repoCanonical == rootCanonical) "" else {
            rootCanonical.path.removePrefix(repoCanonical.path).trimStart(File.separatorChar, '/')
        }
        return if (prefix.isEmpty()) path else "$prefix/$path"
    }

    suspend fun stage(root: File, paths: List<String>): String = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root) ?: throw GitException("No Git repository found")
        Git.open(repoDir).use { git ->
            for (path in paths) {
                val repoRel = relativeToRepo(repoDir, root, path)
                val file = File(repoDir, repoRel)
                if (file.exists()) {
                    git.add().addFilepattern(repoRel).call()
                } else {
                    git.rm().addFilepattern(repoRel).call()
                }
            }
            "Staged ${paths.size} file(s)"
        }
    }

    suspend fun unstage(root: File, paths: List<String>): String = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root) ?: throw GitException("No Git repository found")
        Git.open(repoDir).use { git ->
            // Mixed reset of the named paths returns them to HEAD state in the index.
            val reset = git.reset().setRef("HEAD")
            paths.forEach { reset.addPath(relativeToRepo(repoDir, root, it)) }
            reset.call()
            "Unstaged ${paths.size} file(s)"
        }
    }

    suspend fun commit(
        root: File,
        message: String,
        authorName: String,
        authorEmail: String
    ): String = withContext(Dispatchers.IO) {
        require(message.isNotBlank()) { "Commit message must not be blank" }
        val repoDir = discoverRepository(root) ?: throw GitException("No Git repository found")
        Git.open(repoDir).use { git ->
            val staged = git.status().call()
            val stagedPaths = (staged.added + staged.changed + staged.removed).distinct()
            if (stagedPaths.isEmpty()) {
                throw GitException("Nothing is staged. Stage files first (the commit preview shows what will be included).")
            }
            val suspicious = stagedPaths.filter { looksLikeSecret(it) }.sorted()
            if (suspicious.isNotEmpty()) {
                throw GitException(
                    "Refusing to commit secret-looking file(s): ${suspicious.joinToString(", ")}. " +
                        "Unstage them (or add them to .gitignore) and try again."
                )
            }
            val rev = git.commit()
                .setMessage(message.trim())
                .setAuthor(authorName.ifBlank { "CodePilot AI" }, authorEmail.ifBlank { "noreply@codepilot.local" })
                .setCommitter(authorName.ifBlank { "CodePilot AI" }, authorEmail.ifBlank { "noreply@codepilot.local" })
                .call()
            "Committed ${rev.name.take(7)}: ${rev.shortMessage}"
        }
    }

    suspend fun log(root: File, maxCount: Int = 30): List<CommitInfo> = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root) ?: throw GitException("No Git repository found")
        Git.open(repoDir).use { git ->
            val commits = git.log().setMaxCount(maxCount.coerceIn(1, 200)).call()
            val out = mutableListOf<CommitInfo>()
            for (rev: RevCommit in commits) {
                out.add(
                    CommitInfo(
                        hash = rev.name,
                        shortHash = rev.name.take(7),
                        message = rev.shortMessage.orEmpty(),
                        authorName = rev.authorIdent?.name.orEmpty(),
                        authorEmail = rev.authorIdent?.emailAddress.orEmpty(),
                        timeMillis = rev.commitTime.toLong() * 1000L
                    )
                )
            }
            out
        }
    }

    suspend fun branches(root: File, includeRemote: Boolean = true): List<BranchInfo> = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root) ?: throw GitException("No Git repository found")
        Git.open(repoDir).use { git ->
            val current = git.repository.branch
            val locals = git.branchList().call().map { ref: Ref ->
                BranchInfo(shortName(ref), refName(ref) == current, isRemote = false)
            }
            val remotes = if (includeRemote) {
                git.branchList().setListMode(org.eclipse.jgit.api.ListBranchCommand.ListMode.REMOTE).call()
                    .map { ref: Ref -> BranchInfo(shortName(ref), isCurrent = false, isRemote = true) }
            } else emptyList()
            (locals + remotes).distinctBy { it.name + it.isRemote }
        }
    }

    suspend fun createBranch(root: File, name: String, checkout: Boolean): String = withContext(Dispatchers.IO) {
        require(name.isNotBlank()) { "Branch name must not be blank" }
        val repoDir = discoverRepository(root) ?: throw GitException("No Git repository found")
        Git.open(repoDir).use { git ->
            git.branchCreate().setName(name.trim()).setStartPoint("HEAD").call()
            if (checkout) git.checkout().setName(name.trim()).call()
            "Created branch ${name.trim()}" + if (checkout) " and switched to it" else ""
        }
    }

    suspend fun checkout(root: File, name: String): String = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root) ?: throw GitException("No Git repository found")
        Git.open(repoDir).use { git ->
            try {
                git.checkout().setName(name).call()
                "Switched to branch $name"
            } catch (e: Exception) {
                throw GitException(
                    "Checkout of '$name' failed (${e.javaClass.simpleName}: ${e.message}). " +
                        "Uncommitted changes may conflict — commit or stash them first (CodePilot does not stash)."
                )
            }
        }
    }

    suspend fun fetch(root: File, token: String?): String = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root) ?: throw GitException("No Git repository found")
        Git.open(repoDir).use { git ->
            try {
                val cmd = git.fetch().setRemote("origin")
                credentials(token)?.let { cmd.setCredentialsProvider(it) }
                cmd.call()
                "Fetched from origin"
            } catch (e: Exception) {
                throw GitException(sanitize("Fetch failed: ${e.message ?: e.javaClass.simpleName}", token))
            }
        }
    }

    suspend fun pull(root: File, token: String?): String = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root) ?: throw GitException("No Git repository found")
        Git.open(repoDir).use { git ->
            try {
                val cmd = git.pull().setRemote("origin")
                credentials(token)?.let { cmd.setCredentialsProvider(it) }
                val result = cmd.call()
                val conflicts = git.status().call().conflicting
                when {
                    conflicts.isNotEmpty() ->
                        "Pull brought in changes but left conflicts in: ${conflicts.joinToString(", ")}. " +
                            "Resolve them in the editor (look for <<<<<<< markers), then stage the files."
                    result.isSuccessful -> "Pull complete (up to date or fast-forwarded)."
                    else -> "Pull finished with merge result: ${result.mergeResult?.mergeStatus}. Check the file list for conflicts."
                }
            } catch (e: Exception) {
                throw GitException(sanitize("Pull failed: ${e.message ?: e.javaClass.simpleName}", token))
            }
        }
    }

    suspend fun push(root: File, token: String?): String = withContext(Dispatchers.IO) {
        val repoDir = discoverRepository(root) ?: throw GitException("No Git repository found")
        Git.open(repoDir).use { git ->
            try {
                val cmd = git.push().setRemote("origin").setForce(false)
                credentials(token)?.let { cmd.setCredentialsProvider(it) }
                val updates = cmd.call()
                val failures = updates.flatMap { it.remoteUpdates }
                    .filter { it.status != org.eclipse.jgit.transport.RemoteRefUpdate.Status.OK &&
                        it.status != org.eclipse.jgit.transport.RemoteRefUpdate.Status.UP_TO_DATE }
                if (failures.isEmpty()) {
                    "Push complete."
                } else {
                    "Push reported problems: " + failures.joinToString("; ") { "${it.remoteName}: ${it.status} ${it.message ?: ""}" }
                }
            } catch (e: Exception) {
                throw GitException(sanitize("Push failed: ${e.message ?: e.javaClass.simpleName}", token))
            }
        }
    }

    private fun refName(ref: Ref): String =
        ref.name.removePrefix("refs/heads/").removePrefix("refs/remotes/")

    private fun shortName(ref: Ref): String = refName(ref)

    companion object {
        /** Names that almost always mean credentials — commit() refuses these. */
        fun looksLikeSecret(path: String): Boolean {
            val name = path.substringAfterLast('/').lowercase()
            return name == ".env" || name.startsWith(".env.") ||
                name == "id_rsa" || name == "id_ed25519" || name == "credentials" ||
                name == "credentials.json" || name.endsWith(".key") || name.endsWith(".pem") ||
                name.endsWith(".p12") || name.endsWith(".keystore") || name == ".npmrc"
        }
    }
}
