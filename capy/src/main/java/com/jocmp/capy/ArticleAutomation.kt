package com.jocmp.capy

import com.jocmp.capy.common.TimeHelpers
import com.jocmp.capy.db.Database
import com.jocmp.capy.persistence.ArticleRuleMatchRecords
import com.jocmp.capy.persistence.SavedSearchRecords
import java.time.ZonedDateTime

class ArticleAutomation(
    private val database: Database,
    private val preferences: AccountPreferences,
) {
    private val savedSearchRecords = SavedSearchRecords(database)
    private val ruleMatchRecords = ArticleRuleMatchRecords(database)

    fun evaluate(article: ArticleAutomationArticle): ArticleAutomationResult {
        val legacyMuted = preferences.filterKeywords.get().any { keyword ->
            matchesPattern(article.title.orEmpty(), keyword) ||
                    matchesPattern(article.summary.orEmpty(), keyword) ||
                    matchesPattern(article.contentHTML.orEmpty(), keyword)
        }

        return preferences.automationRules.get()
            .filter {
                it.enabled &&
                    !it.aiEnabled &&
                    it.automationConditions().isNotEmpty() &&
                    it.actions.isNotEmpty()
            }
            .filter { it.matchesAutomationArticle(article) }
            .fold(ArticleAutomationResult(mute = legacyMuted)) { result, rule ->
                result.withRuleMatch(rule)
            }
    }

    fun resultForAiMatch(
        rule: ArticleAutomationRule,
        explanation: String,
    ): ArticleAutomationResult {
        return ArticleAutomationResult().withRuleMatch(
            rule = rule,
            explanation = explanation,
        )
    }

    fun applyLocalActions(
        articleID: String,
        result: ArticleAutomationResult,
        updatedAt: ZonedDateTime = TimeHelpers.nowUTC(),
    ) {
        if (result.markRead) {
            database.articlesQueries.markRead(
                articleIDs = listOf(articleID),
                read = true,
                lastReadAt = updatedAt.toEpochSecond(),
            )
        }

        if (result.star) {
            database.articlesQueries.markStarred(
                articleID = articleID,
                starred = true,
                lastUnstarredAt = null,
            )
        }

        result.categoryName?.let { categoryName ->
            val categoryID = SavedSearchRecords.automationID(categoryName)
            savedSearchRecords.upsert(
                id = categoryID,
                name = categoryName,
            )
            savedSearchRecords.upsertArticle(
                articleID = articleID,
                savedSearchID = categoryID,
            )
        }

        if (result.notify) {
            database.article_notificationsQueries.createNotification(article_id = articleID)
        }

        logMatches(
            articleID = articleID,
            result = result,
            matchedAt = updatedAt,
        )
    }

    fun logMatches(
        articleID: String,
        result: ArticleAutomationResult,
        matchedAt: ZonedDateTime = TimeHelpers.nowUTC(),
    ) {
        if (result.matches.isEmpty()) {
            return
        }

        ruleMatchRecords.insert(
            articleID = articleID,
            matches = result.matches,
            matchedAt = matchedAt,
        )
    }

    fun clearMutedArticle(articleID: String) {
        database.articlesQueries.deletePageByID(articleID)
    }

    private fun ArticleAutomationRule.categoryName(): String? {
        if (ArticleRuleAction.CATEGORIZE !in actions) {
            return null
        }

        return categoryName.trim().ifBlank { name.trim() }.ifBlank { null }
    }

    private fun ArticleAutomationResult.withRuleMatch(
        rule: ArticleAutomationRule,
        explanation: String? = null,
    ): ArticleAutomationResult {
        val keep = ArticleRuleAction.KEEP in rule.actions

        return copy(
            mute = (mute || ArticleRuleAction.MUTE in rule.actions) && !keep,
            markRead = markRead || ArticleRuleAction.MARK_READ in rule.actions,
            star = star || ArticleRuleAction.STAR in rule.actions,
            categoryName = categoryName ?: rule.categoryName(),
            notify = notify || ArticleRuleAction.NOTIFY in rule.actions,
            matches = matches + rule.toMatch(explanation),
        )
    }

    private fun ArticleAutomationRule.toMatch(
        providedExplanation: String? = null,
    ): ArticleAutomationMatch {
        val activeConditions = automationConditions()
        val displayName = name.trim()
            .ifBlank { if (aiEnabled) aiCriterion.trim() else pattern.trim() }
            .ifBlank { id }
        val explanation = providedExplanation?.trim()?.ifBlank { null }
            ?: if (activeConditions.size == 1) {
                val condition = activeConditions.single()
                "Matched ${condition.field.name.lowercase()} rule \"$displayName\" with ${condition.operator.name.lowercase()} \"${condition.value.trim()}\"."
            } else {
                "Matched ${matchMode.name.lowercase()} rule \"$displayName\" with ${activeConditions.size} conditions."
            }

        return ArticleAutomationMatch(
            ruleID = id,
            ruleName = displayName,
            actions = actions,
            explanation = explanation,
        )
    }

    private fun matchesPattern(value: String, pattern: String): Boolean {
        val query = pattern.trim()

        if (query.isEmpty()) {
            return false
        }

        return if (query.length > 2 && query.startsWith("/") && query.endsWith("/")) {
            val regexPattern = query.substring(1, query.lastIndex)
            val regex = compiledKeywordRegexCache.getOrPut(regexPattern) {
                runCatching { Regex(regexPattern, RegexOption.IGNORE_CASE) }.getOrNull()
            }
            regex?.containsMatchIn(value) == true
        } else {
            value.contains(query, ignoreCase = true)
        }
    }

    companion object {
        private val compiledKeywordRegexCache = java.util.concurrent.ConcurrentHashMap<String, Regex?>()
    }
}

data class ArticleAutomationArticle(
    val title: String?,
    val author: String?,
    val summary: String?,
    val contentHTML: String?,
    val feedTitle: String,
    val feedURL: String,
)

data class ArticleAutomationResult(
    val mute: Boolean = false,
    val markRead: Boolean = false,
    val star: Boolean = false,
    val categoryName: String? = null,
    val notify: Boolean = false,
    val matches: List<ArticleAutomationMatch> = emptyList(),
) {
    val shouldMarkReadRemotely: Boolean
        get() = mute || markRead
}

data class ArticleAutomationMatch(
    val ruleID: String,
    val ruleName: String,
    val actions: Set<ArticleRuleAction>,
    val explanation: String,
)
