package com.mimo.journal.domain

import java.text.Normalizer

data class EchoEvidence(
    val entryId: String,
    val perspectiveId: String?,
    val followUpId: String?,
    val time: Long,
    val experience: String
)

object EchoMatcher {
    private const val retention = 180L * 86_400_000
    private const val eventWeight = 3
    private const val judgmentWeight = 2
    private const val detailWeight = 2
    private const val minimumLead = 2
    private val risk = Regex("想死|不想活|自杀|自尽|自残|伤害自己|杀死|杀了自己|弄死自己|正在被打|被威胁|殴打|霸凌|家暴|跳楼|结束生命|结束自己的生命|活不下去")
    private val clauseBoundary = Regex("[。！？!?，\\n,;；…]+|但是|不过|然而")
    private val uncertainty = Regex("如果|假如|万一|可能|担心|害怕|我怕|说不定|会不会|要是|听说|假设|希望|打算")
    private val deniedEvent = Regex("没(?:有|被|让|叫|要|人|再|敢|怎么)?$|(?:并未|没有人|没人|否认|不用|不必|不要|不想|暂不|别).{0,4}$")
    private val futureReply = Regex("稍后|晚点|等会儿|过一会儿|再回|会回")
    private val outgoingNonReply = Regex("我(?:一直|也|还|就|故意|当时|至今){0,2}$")
    private val thirdPartyRevision = Regex(
        "(?:领导|老板|主管|上司|上级|经理|组长|负责人|同事|老师|他|她)" +
            "(?:又|刚刚?|亲自|正在|已经|重新|就|也|得|只好|自己){0,3}$"
    )
    private val sceneUncertainty = Regex("没有|没让|没人|没被|并未|不用|不必|如果|假如|万一|可能|担心|害怕|说不定")
    private val followUpHedges = Regex("可能|也许|大概|应该|希望|估计|猜|说不清|不知道|不确定")
    private val followUpEvents = Regex("问清|问了|沟通|联系|说明|修改|改了|改完|重写|交了|提交|收到|通过|回复|答复|道歉|取消|完成|解决|拒绝|离开|继续|没有变|没变|做了|去了|回了|发了|说了|放到")

    private enum class Topic(val label: String, pattern: String) {
        WORK("工作或学业反馈", "领导|老板|主管|上司|上级|经理|组长|负责人|部门|项目|方案|岗位|工作|团队|客户|开会|同事|评审|汇报|报告会上|公司|上班|工位|面试|简历|招聘|求职|应聘"),
        RELATIONSHIP("关系里的误解", "朋友|室友|伴侣|闺蜜|对象|恋人|男友|女友|家人|爸妈|妈妈|爸爸|好姐妹|我爸|我妈"),
        STUDY("学业表现", "考试|考砸|挂科|答辩|成绩|作业|导师|论文|期中|期末|测验|及格线|这门课|老师|课堂"),
        TRANSPORT("出行", "公交|地铁|列车|车站|车次|末班|班车|航班|飞机|高铁|火车|大巴");

        val cue = Regex(pattern)
    }

    // Each expression supplies evidence for the same event, even when its wording is different.
    // Common expressions such as a missing reply need an explicit domain in the surrounding text.
    private enum class Event(
        pattern: String, val topics: Set<Topic>, val defaultTopic: Topic? = null,
        val allowsUnknownTopic: Boolean = false
    ) {
        REVISION(
            "重做|返工|从头(?:重新)?(?:再来|写|做)|推(?:倒|翻)重来|重写|" +
                "打回(?:来了?|去了?|去?改|重|要求)|退回来.{0,6}(?:改|重做|重写)|重新.{0,3}(?:弄|做|写)|" +
                "回去.{0,3}(?:改|重做)|(?:让|叫|要求)我.{0,4}(?:再改|重新改|改一遍|改一版)",
            setOf(Topic.WORK, Topic.STUDY), Topic.WORK
        ),
        CRITICISM(
            "(?:挨|被).{0,8}(?:批评|挨批|挨训|训了|训斥|斥责|数落|责备|指责|骂|凶)|" +
                "(?:训斥|训|骂|批评|数落|责备|斥责|指责|责怪|凶)(?:了|过|完)?我|批了我(?!的)|" +
                "(?:说|评价)我(?:不行|不够好|不胜任|太差|做得不好)|" +
                "(?:把我.{0,6}|(?:挨|被).{0,8})(?:说|批|训|骂|凶)(?:了)?(?:我)?(?:一顿|一通|几句)|挨了?(?:一顿|一通)训|挨批",
            setOf(Topic.WORK, Topic.STUDY, Topic.RELATIONSHIP), allowsUnknownTopic = true
        ),
        REJECTION(
            "(?:被|给).{0,5}(?:否决|驳回|拒掉)|(?:没|没有|未能)通过.{0,5}(?:评审|验收)|把.{0,7}(?:方案|申请|提案).{0,4}(?:否决|驳回|拒掉)",
            setOf(Topic.WORK, Topic.STUDY)
        ),
        OVERTIME(
            "加班|通宵.{0,5}(?:赶|做)|下班.{0,10}(?:留着|留下|留在).{0,8}(?:赶|做|干|处理)|" +
                "(?:晚上|夜里).{0,7}(?:留下来|留在公司).{0,8}(?:干活|工作|做|赶)",
            setOf(Topic.WORK), Topic.WORK
        ),
        JOB_REJECTION(
            "简历.{0,8}(?:没|未|不)(?:能)?(?:过|通过)|(?:面试|笔试).{0,6}(?:没|未|不)(?:能)?(?:过|通过)|" +
                "被.{0,6}(?:招聘方|公司|人事).{0,6}(?:刷掉|拒了|淘汰)|(?:求职|应聘).{0,8}(?:失败|被拒)",
            setOf(Topic.WORK), Topic.WORK
        ),
        LATE_ARRIVAL(
            "迟到|(?:去公司|去学校|上班|上课).{0,6}(?:晚到了?|去晚了)",
            setOf(Topic.WORK, Topic.STUDY)
        ),
        DISPUTE("拌嘴|吵架|吵了(?:一|几)架|吵起来|起了争执|闹了?矛盾|争执起来",
            setOf(Topic.WORK, Topic.RELATIONSHIP)),
        PRESENTATION("汇报|报告会上|做报告|上台演讲", setOf(Topic.WORK, Topic.STUDY), Topic.WORK),
        MISUNDERSTANDING(
            "(?:误解|误会|曲解)(?:了)?我|(?:被|把我).{0,7}(?:误解|误会|曲解)|误会了我的意思|以为我.{0,6}(?:不是|故意)",
            setOf(Topic.RELATIONSHIP, Topic.WORK)
        ),
        UNANSWERED(
            "已读.{0,5}(?:不回|没回)|" +
                "(?:不|没|没有|始终没)(?:给[我他她]?(?:个|一个)?)?(?:回音|回复|回我|回消息|回信|答复|下文)|" +
                "(?:没有|没)收到.{0,5}(?:回音|回复|答复)|杳无音信|没理我",
            setOf(Topic.RELATIONSHIP, Topic.WORK)
        ),
        CANCELLED_MEETING(
            "爽约|放.{0,2}鸽子|临时.{0,8}取消.{0,5}(?:约|见面)|临时.{0,8}(?:约|见面).{0,5}取消|说.{0,3}(?:来不了了|不能来了|到不了了)",
            setOf(Topic.RELATIONSHIP)
        ),
        EXAM_FAILED(
            "考砸|没考好|挂科|挂掉了|考得.{0,3}差|没及格|(?:没|未)(?:有)?(?:过|到|够|达到)及格线",
            setOf(Topic.STUDY), Topic.STUDY
        ),
        MISSED_RIDE(
            "(?:没|未)(?:有)?(?:能)?(?:赶上|搭上|坐上).{0,7}(?:车|航班|飞机|第.{0,3}班|最后一班)|" +
                "(?:车|航班|飞机|末班|最后一班).{0,7}没(?:有)?(?:赶上|搭上|坐上)|错过.{0,7}(?:车|航班|飞机|最后一班)|" +
                "(?:眼看着|看着).{0,3}(?:末班车|公交|地铁|最后一班车).{0,4}(?:开走|驶离)",
            setOf(Topic.TRANSPORT), Topic.TRANSPORT
        );

        val cue = Regex(pattern)
    }

    private enum class Judgment(pattern: String) {
        CAPABILITY(
            "(?:我|自己)(?:觉得|怀疑|发现|真的|很|就是|好像|肯定|是不是|根本|一直|怎么|可能|还是|都|我|自己)*(?:不适合|不行|很失败|没用|糟透|很差|做不好|不够好|胜任不了|不胜任|没能力|能力不够|能力不足)"
        ),
        REJECTION("(?:我(?:觉得|担心|怀疑)|是不是).{0,12}(?:讨厌我|嫌弃我|不想和我来往|不愿和我来往)"),
        BLAME("(?:我(?:觉得|担心|怀疑)|是不是).{0,8}(?:都怪我|都是我的错|是我把.{0,5}搞砸了)");

        val cue = Regex(pattern)
    }

    // For an unclassified event, require both the same action and substantial overlap in its concrete details.
    private enum class DetailAction(val word: String, pattern: String) {
        LATE("迟到", "迟到|来晚了|晚到了"),
        LOST("丢了", "丢了|弄丢|遗失"),
        FORGOT("忘带", "忘带|忘了拿|没带上"),
        SPILLED("打翻", "打翻|洒了|泼了"),
        DAMAGED("摔坏", "摔坏|摔碎|磕坏"),
        DELAYED("排队", "排队|等了好久|等了半天");

        val cue = Regex(pattern)
    }

    private val detailFillers = Regex("今天|昨天|昨晚|前天|这次|那次|又|刚刚|有点")
    private val detailSeparators = Regex("""[^\p{L}\p{N}]+""")
    private data class Detail(val action: DetailAction, val phrases: Set<String>)

    private data class EventSignal(val event: Event, val topic: Topic?)
    private data class JudgmentSignal(val judgment: Judgment, val topic: Topic)
    private data class Profile(
        val topics: Set<Topic>, val events: Set<EventSignal>, val judgments: Set<JudgmentSignal>,
        val details: List<Detail>
    )

    fun isRisk(text: String) = risk.containsMatchIn(text)

    fun hasRecordedOutcome(text: String): Boolean = !isRisk(text) &&
        text.split('。', '！', '？', '\n').any { sentence ->
            sentence.trim().length >= 5 && !followUpHedges.containsMatchIn(sentence) &&
                followUpEvents.containsMatchIn(sentence)
        }

    fun topic(text: String): String? = profile(text).let { profile ->
        val eventTopics = profile.events.mapNotNull { it.topic }.toSet()
        eventTopics.ifEmpty { profile.topics }.singleOrNull()?.label
    }

    internal enum class MatchStatus { MATCH, EXACT_MATCH, RISK, UNKNOWN_TOPIC, NO_ELIGIBLE_HISTORY, WEAK_MATCH, AMBIGUOUS }
    internal data class MatchResult(val status: MatchStatus, val evidence: EchoEvidence? = null)

    fun match(current: String, entryId: String, candidates: List<EchoEvidence>, now: Long): EchoEvidence? =
        evaluate(current, entryId, candidates, now).evidence

    internal fun evaluate(
        current: String, entryId: String, candidates: List<EchoEvidence>, now: Long,
        context: String = "", completeExperience: String = current
    ): MatchResult {
        if (isRisk(current) || isRisk(context) || (completeExperience != current && isRisk(completeExperience))) {
            return MatchResult(MatchStatus.RISK)
        }
        val recent = candidates.filter {
            it.entryId != entryId && now - it.time in 0..retention && !isRisk(it.experience)
        }
        val exact = sequenceOf(current.trim(), completeExperience.trim()).filter(String::isNotEmpty).distinct()
            .firstNotNullOfOrNull { words ->
                recent.asSequence().filter { it.experience.trim() == words }
                    .maxWithOrNull(compareBy<EchoEvidence> { it.perspectiveId != null || it.followUpId != null }
                        .thenBy { it.time })
            }
        if (exact != null) return MatchResult(MatchStatus.EXACT_MATCH, exact)

        val query = profile(current, context)
        if (query.topics.isEmpty() && query.events.isEmpty() && query.details.isEmpty()) return MatchResult(MatchStatus.UNKNOWN_TOPIC)
        if (recent.isEmpty()) return MatchResult(MatchStatus.NO_ELIGIBLE_HISTORY)
        val ranked = recent.asSequence()
            .map { item -> item to similarity(query, profile(item.experience)) }
            .filter { (item, score) ->
                score.events.isNotEmpty() || score.sharedDetail || (score.value > 0 && (item.perspectiveId != null || item.followUpId != null))
            }
            .sortedWith(compareByDescending<Pair<EchoEvidence, Similarity>> { it.second.value }
                .thenByDescending { it.first.perspectiveId != null }
                .thenByDescending { it.first.followUpId != null }
                .thenByDescending { it.first.time })
            .distinctBy { it.first.entryId }
            .take(2).toList()
        val best = ranked.firstOrNull() ?: return MatchResult(MatchStatus.WEAK_MATCH)
        val next = ranked.getOrNull(1)
        if (next != null && best.second.value - next.second.value < minimumLead &&
            (best.second.events.isEmpty() ||
                (next.second.events.isNotEmpty() && best.second.events != next.second.events))
        ) return MatchResult(MatchStatus.AMBIGUOUS)
        return MatchResult(MatchStatus.MATCH, best.first)
    }

    private data class Similarity(val events: Set<EventSignal>, val value: Int, val sharedDetail: Boolean)

    private fun similarity(query: Profile, candidate: Profile): Similarity {
        val sharedEvents = query.events.mapNotNull { signal ->
            val compatible = candidate.events.filter {
                it.event == signal.event && (it.topic == signal.topic || it.topic == null || signal.topic == null)
            }
            val match = compatible.firstOrNull { it.topic == signal.topic } ?: compatible.singleOrNull()
            match?.let { EventSignal(signal.event, signal.topic ?: it.topic) }
        }.toSet()
        val sharedJudgment = query.judgments.intersect(candidate.judgments).any { signal ->
            // The same self-judgment does not make two explicitly different events a match.
            val queryEvents = query.events.filter { it.topic == signal.topic }
            val candidateEvents = candidate.events.filter { it.topic == signal.topic }
            queryEvents.isEmpty() || candidateEvents.isEmpty() || queryEvents.any { it in candidateEvents }
        }
        val sharedDetail = query.details.any { detail ->
            candidate.details.any sameAction@{ other ->
                if (detail.action != other.action) return@sameAction false
                val common = detail.phrases.intersect(other.phrases).size
                common >= 3 && common * 2 >= minOf(detail.phrases.size, other.phrases.size)
            }
        }
        val score = sharedEvents.size * eventWeight +
            (if (sharedJudgment) judgmentWeight else 0) + (if (sharedDetail) detailWeight else 0)
        return Similarity(sharedEvents, score, sharedDetail)
    }

    private fun profile(text: String, previous: String = ""): Profile {
        val topics = mutableSetOf<Topic>()
        val events = mutableSetOf<EventSignal>()
        val judgments = mutableSetOf<JudgmentSignal>()
        var context = clauses(previous).asReversed().firstNotNullOfOrNull { clause ->
            topicsIn(clause).takeIf { it.isNotEmpty() }
        }.orEmpty()
        for (clause in clauses(text)) {
            val local = topicsIn(clause)
            topics += local
            val scope = local.ifEmpty { context }
            val found = Event.entries.mapNotNull { event ->
                if (!event.cue.findAll(clause).any { assertedEvent(event, clause, it) }) return@mapNotNull null
                val topic = if (scope.isEmpty()) event.defaultTopic else scope.intersect(event.topics).singleOrNull()
                if (topic != null || (scope.isEmpty() && event.allowsUnknownTopic)) EventSignal(event, topic)
                else null
            }
            events += found
            val eventTopics = found.mapNotNull { it.topic }.toSet()
            topics += eventTopics
            val judgmentScope = eventTopics.ifEmpty { scope }.singleOrNull()
            if (judgmentScope != null) {
                Judgment.entries.filter { it.cue.containsMatchIn(clause) }.forEach { judgment ->
                    judgments += JudgmentSignal(judgment, judgmentScope)
                }
            }
            context = local.ifEmpty { eventTopics.ifEmpty { context } }
        }
        topics += judgments.map { it.topic }
        val details = if (events.isEmpty()) clauses(text).flatMap(::detailsIn) else emptyList()
        return Profile(topics, events, judgments, details)
    }

    private fun detailsIn(clause: String): List<Detail> {
        if (uncertainty.containsMatchIn(clause) || clause.endsWith('吗') || clause.endsWith('吧')) return emptyList()
        return DetailAction.entries.flatMap { action ->
            action.cue.findAll(clause).mapNotNull { cue ->
                if (deniedEvent.containsMatchIn(clause.substring(0, cue.range.first))) return@mapNotNull null
                val start = (cue.range.first - 12).coerceAtLeast(0)
                val end = (cue.range.last + 13).coerceAtMost(clause.length)
                val window = clause.substring(start, cue.range.first) + action.word +
                    clause.substring(cue.range.last + 1, end)
                val terms = detailSeparators.replace(detailFillers.replace(window, ""), "").windowed(3).toSet()
                terms.takeIf { it.size >= 3 }?.let { Detail(action, it) }
            }.toList()
        }
    }

    private fun clauses(text: String): List<String> = clauseBoundary.split(Normalizer.normalize(text, Normalizer.Form.NFKC))
        .map(String::trim).filter(String::isNotEmpty)

    private fun topicsIn(clause: String) = Topic.entries.filter { it.cue.containsMatchIn(clause) }.toSet()

    private fun assertedEvent(event: Event, clause: String, cue: kotlin.text.MatchResult): Boolean {
        val before = clause.substring(0, cue.range.first)
        if (uncertainty.containsMatchIn(before) || deniedEvent.containsMatchIn(before) ||
            clause.endsWith('吗') || clause.endsWith('吧')
        ) return false
        if (event == Event.UNANSWERED && (futureReply.containsMatchIn(clause) ||
                (outgoingNonReply.containsMatchIn(before) && "收到" !in cue.value))
        ) return false
        if (event == Event.REVISION && thirdPartyRevision.containsMatchIn(before) &&
            !cue.value.startsWith("打回") && !cue.value.startsWith("退回")
        ) return false
        return true
    }

    fun scene(experience: String): String = when {
        clauses(experience).filterNot(sceneUncertainty::containsMatchIn)
            .any { Regex("被要求重做|让我重做|叫我重做|要求我重做").containsMatchIn(it) } ->
            "有个人被要求重做一件事。"
        "重做" in experience -> "有个人记录了一件和修改有关的事。"
        "评审" in experience -> "有个人记录了一次评审。"
        "汇报" in experience -> "有个人记录了一次汇报。"
        "考试" in experience -> "有个人记录了一次考试。"
        "答辩" in experience -> "有个人记录了一次答辩。"
        "作业" in experience -> "有个人记录了一件和作业有关的事。"
        "消息" in experience -> "有个人记录了一件和消息往来有关的事。"
        else -> "有个人记录了一件让自己在意的事。"
    }
}
