package com.yonukitube.goopleplay

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class GitHubApi {

    companion object {
        private const val API = "https://api.github.com"
    }

    private fun requestText(
        method: String,
        path: String,
        token: String,
        body: JSONObject? = null
    ): String {
        require(path.startsWith("/")) {
            "Invalid GitHub API path"
        }

        val connection =
            (URL(API + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15000
                readTimeout = 20000
                instanceFollowRedirects = false

                if (token.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }

                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "GooplePlay-Android")

                if (body != null) {
                    doOutput = true
                    setRequestProperty(
                        "Content-Type",
                        "application/json; charset=utf-8"
                    )
                }
            }

        try {
            if (body != null) {
                connection.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val response = stream?.bufferedReader()?.use {
                it.readText()
            }.orEmpty()

            if (code !in 200..299) {
                val message = try {
                    JSONObject(response).optString(
                        "message",
                        "Unknown error"
                    )
                } catch (_: Exception) {
                    "Unknown error"
                }

                throw IOException("GitHub API HTTP $code: $message")
            }

            return response
        } finally {
            connection.disconnect()
        }
    }

    fun request(
        method: String,
        path: String,
        token: String,
        body: JSONObject? = null
    ): JSONObject {
        val response = requestText(method, path, token, body)
        return if (response.isBlank()) JSONObject() else JSONObject(response)
    }

    fun requestArray(
        method: String,
        path: String,
        token: String = "",
        body: JSONObject? = null
    ): JSONArray {
        val response = requestText(method, path, token, body)
        return JSONArray(response)
    }

    fun getAuthenticatedUser(token: String): JSONObject {
        return request("GET", "/user", token)
    }

    fun getInstallationReport(
        owner: String,
        repo: String,
        token: String
    ): String {
        val result = request(
            "GET",
            "/user/installations?per_page=100",
            token
        )

        val installations = result.optJSONArray("installations")
            ?: return "No installation data returned."

        for (i in 0 until installations.length()) {
            val item = installations.optJSONObject(i) ?: continue
            val account = item.optJSONObject("account") ?: continue

            if (!account.optString("login").equals(owner, true) ||
                !item.optString("app_slug").equals("goopleplay", true)
            ) continue

            val id = item.optLong("id")
            val permissions = item.optJSONObject("permissions")
            val repositories = request(
                "GET",
                "/user/installations/$id/repositories?per_page=100",
                token
            ).optJSONArray("repositories")

            var selected = false
            if (repositories != null) {
                for (j in 0 until repositories.length()) {
                    val repository = repositories.optJSONObject(j) ?: continue
                    if (repository.optString("full_name")
                            .equals("$owner/$repo", true)
                    ) {
                        selected = true
                        break
                    }
                }
            }

            return "Installation: found\n" +
                "Account: $owner\n" +
                "Repository selected: $selected\n" +
                "Contents permission: " +
                (permissions?.optString("contents") ?: "not listed") + "\n" +
                "Pull requests permission: " +
                (permissions?.optString("pull_requests") ?: "not listed")
        }

        return "No GooplePlay installation found for @$owner."
    }

    private fun validateRepoPart(value: String) {
        require(value.matches(Regex("[A-Za-z0-9_.-]+"))) {
            "Invalid repository name"
        }
    }

    // GitHub Contents paths may contain spaces and parentheses in PNG filenames.
    // Validate each segment against traversal, then URL-encode it independently.
    private fun encodeContentPath(path: String): String {
        require(
            path.isNotBlank() &&
            path.split("/").all { segment ->
                segment.isNotBlank() &&
                segment != "." &&
                segment != ".." &&
                segment.matches(Regex("[A-Za-z0-9_. ()-]+"))
            }
        ) {
            "Invalid file path"
        }

        return path.split("/").joinToString("/") { segment ->
            java.net.URLEncoder.encode(segment, "UTF-8")
                .replace("+", "%20")
        }
    }

    fun getRepository(
        owner: String,
        repo: String,
        token: String
    ): JSONObject {
        validateRepoPart(owner)
        validateRepoPart(repo)
        return request("GET", "/repos/$owner/$repo", token)
    }

    fun createFork(
        owner: String,
        repo: String,
        token: String
    ): JSONObject {
        validateRepoPart(owner)
        validateRepoPart(repo)

        return request(
            "POST",
            "/repos/$owner/$repo/forks",
            token,
            JSONObject()
        )
    }


    fun getOrCreateFork(
        sourceOwner: String,
        sourceRepo: String,
        token: String
    ): JSONObject {
        val username = getAuthenticatedUser(token).optString("login")

        if (username.isBlank()) {
            throw IOException("Could not identify GitHub account.")
        }

        validateRepoPart(username)

        try {
            val existing = getRepository(username, sourceRepo, token)
            val parent = existing.optJSONObject("parent")
            val parentName = parent?.optString("full_name").orEmpty()

            if (
                existing.optBoolean("fork") &&
                parentName.equals(
                    "$sourceOwner/$sourceRepo",
                    ignoreCase = true
                )
            ) {
                existing.put("fork_already_existed", true)
                return existing
            }

            throw IOException(
                "A repository with this name already exists in your account."
            )

        } catch (e: IOException) {
            if (!e.message.orEmpty().contains("HTTP 404")) {
                throw e
            }
        }

        val created = createFork(sourceOwner, sourceRepo, token)
        created.put("fork_already_existed", false)
        return created
    }


    fun waitForForkReady(
        owner: String,
        repo: String,
        token: String,
        sourceFullName: String,
        attempts: Int = 12
    ): JSONObject {
        validateRepoPart(owner)
        validateRepoPart(repo)

        repeat(attempts) {
            val result = getRepository(owner, repo, token)
            val parent = result.optJSONObject("parent")
            val parentName = parent?.optString("full_name").orEmpty()

            if (
                result.optBoolean("fork") &&
                parentName.equals(sourceFullName, ignoreCase = true)
            ) {
                return result
            }

            Thread.sleep(5000)
        }

        throw IOException("Fork creation is still processing. Try again later.")
    }



    fun getBranch(
        owner: String, repo: String, branch: String, token: String
    ): JSONObject {
        validateRepoPart(owner)
        validateRepoPart(repo)
        val encoded = java.net.URLEncoder.encode(branch, "UTF-8")
        return request("GET", "/repos/$owner/$repo/git/ref/heads/$encoded", token)
    }

    fun createBranchAtSha(
        owner: String,
        repo: String,
        newBranch: String,
        commitSha: String,
        token: String
    ): JSONObject {
        validateRepoPart(owner)
        validateRepoPart(repo)

        require(newBranch.matches(Regex("[A-Za-z0-9._/-]+"))) {
            "Invalid branch name"
        }
        require(commitSha.matches(Regex("[a-fA-F0-9]{40,64}"))) {
            "Invalid commit SHA"
        }

        val body = JSONObject().apply {
            put("ref", "refs/heads/$newBranch")
            put("sha", commitSha)
        }

        return request(
            "POST",
            "/repos/$owner/$repo/git/refs",
            token,
            body
        )
    }

    fun createBranch(
        owner: String, repo: String, baseBranch: String,
        newBranch: String, token: String
    ): JSONObject {
        val base = getBranch(owner, repo, baseBranch, token)
            .getJSONObject("object").getString("sha")

        val body = JSONObject().apply {
            put("ref", "refs/heads/$newBranch")
            put("sha", base)
        }
        return request("POST", "/repos/$owner/$repo/git/refs", token, body)
    }

    fun getFile(
        owner: String, repo: String, path: String,
        branch: String, token: String
    ): JSONObject {
        validateRepoPart(owner)
        validateRepoPart(repo)
        val encodedBranch = java.net.URLEncoder.encode(branch, "UTF-8")
        return request(
            "GET",
            "/repos/$owner/$repo/contents/$path?ref=$encodedBranch",
            token
        )
    }

    fun getDirectory(
        owner: String,
        repo: String,
        path: String,
        branch: String,
        token: String = ""
    ): JSONArray {
        validateRepoPart(owner)
        validateRepoPart(repo)

        require(
            path.isNotBlank() &&
            path.split("/").all {
                it.matches(Regex("[A-Za-z0-9_.-]+")) && it != "." && it != ".."
            }
        ) {
            "Invalid directory path"
        }

        val encodedBranch =
            java.net.URLEncoder.encode(branch, "UTF-8")

        return requestArray(
            "GET",
            "/repos/$owner/$repo/contents/$path?ref=$encodedBranch",
            token
        )
    }

    fun deleteFile(
        owner: String,
        repo: String,
        path: String,
        message: String,
        sha: String,
        branch: String,
        token: String
    ): JSONObject {
        validateRepoPart(owner)
        validateRepoPart(repo)

        val encodedPath = encodeContentPath(path)

        require(sha.matches(Regex("[a-fA-F0-9]{40}"))) {
            "Invalid file SHA"
        }

        val body = JSONObject().apply {
            put("message", message)
            put("sha", sha)
            put("branch", branch)
        }

        return request(
            "DELETE",
            "/repos/$owner/$repo/contents/$encodedPath",
            token,
            body
        )
    }

    fun putFile(
        owner: String, repo: String, path: String,
        message: String, contentBase64: String, sha: String?,
        branch: String, token: String
    ): JSONObject {
        validateRepoPart(owner)
        validateRepoPart(repo)
        val encodedPath = encodeContentPath(path)

        val body = JSONObject().apply {
            put("message", message)
            put("content", contentBase64)
            put("branch", branch)
            if (!sha.isNullOrBlank()) put("sha", sha)
        }

        return request(
            "PUT", "/repos/$owner/$repo/contents/$encodedPath", token, body
        )
    }

    fun createPullRequest(
        title: String, bodyText: String, head: String,
        base: String, token: String
    ): JSONObject {
        val body = JSONObject().apply {
            put("title", title)
            put("body", bodyText)
            put("head", head)
            put("base", base)
        }
        return request(
            "POST",
            "/repos/yonukitube/GooplePlay-Repository/pulls",
            token,
            body
        )
    }

}
