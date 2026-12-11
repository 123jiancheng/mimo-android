package com.mimo.journal.domain

import org.junit.Assert.*
import org.junit.Test

class EchoMatcherTest {
    private val now = 1_800_000_000_000L
    private val message = "领导又让我重做，我是不是不适合这份工作"
    private val old = "上次评审让我重做，我觉得自己不行"
    private val candidate = EchoEvidence("old", "perspective", null, now - 60_000, old)

    @Test fun explicitSharedEventMatches() {
        assertEquals(candidate, EchoMatcher.match(message, "current", listOf(candidate), now))
        assertEquals("有个人被要求重做一件事。", EchoMatcher.scene(old))
    }

    @Test fun excludesCurrentRiskOldAndWeakMatches() {
        assertNull(EchoMatcher.match(message, "old", listOf(candidate), now))
        assertNull(EchoMatcher.match("又要重做，我想死", "current", listOf(candidate), now))
        assertNull(EchoMatcher.match(message, "current", listOf(candidate.copy(experience = "评审结束了")), now))
        assertNull(EchoMatcher.match(message, "current", listOf(candidate.copy(time = now - 181L * 86_400_000)), now))
    }

    @Test fun acceptsFollowUpAndPrefersSavedReplyForTheSameEvent() {
        val follow = candidate.copy(entryId = "another", perspectiveId = null, followUpId = "follow")
        assertEquals(candidate, EchoMatcher.match(message, "current", listOf(candidate, follow), now))
        assertEquals(follow, EchoMatcher.match(message, "current", listOf(follow), now))
    }

    @Test fun keepsSpeculationOutOfFollowUpEvidence() {
        assertTrue(EchoMatcher.hasRecordedOutcome("后来问清要求，修改后通过。"))
        assertFalse(EchoMatcher.hasRecordedOutcome("我觉得他可能不会回复。"))
        assertFalse(EchoMatcher.hasRecordedOutcome("不知道怎么样。"))
    }

    @Test fun skipsExplicitDangerAndWeakJudgments() {
        assertNull(EchoMatcher.match("领导又让我重做，我今晚准备自尽", "current", listOf(candidate), now))
        val weak = candidate.copy(experience = "我听到领导说这个安排不行")
        assertNull(EchoMatcher.match("领导，我觉得这个方案不行", "current", listOf(weak), now))
        assertEquals("有个人记录了一件和修改有关的事。", EchoMatcher.scene("评审后没人让我重做，我还是觉得自己不行"))
    }

    @Test fun identicalPlainExperienceMatchesWithoutKnownTopicOrFollowUp() {
        val words = "下雨时错过末班车，站台只剩下我一个人"
        val plain = candidate.copy(experience = words, perspectiveId = null)
        assertEquals(plain, EchoMatcher.match(words, "current", listOf(plain), now))
        assertEquals(plain, EchoMatcher.match("下雨了，没赶上车", "current", listOf(plain), now))
    }

    @Test fun identicalPlainExperienceCanSpanTwoTurns() {
        val earlier = "下雨时错过末班车\n站台只剩下我一个人"
        val plain = candidate.copy(experience = earlier, perspectiveId = null)
        val result = EchoMatcher.evaluate(earlier.substringAfter('\n'), "current", listOf(plain), now,
            context = earlier.substringBefore('\n'), completeExperience = earlier)
        assertEquals(plain, result.evidence)
    }


    @Test fun recognizesDifferentWordingForTheSameKindOfEvent() {
        val incident = candidate.copy(experience = "领导又骂我了")
        assertEquals(incident, EchoMatcher.match("主管当众训了我一顿", "current", listOf(incident), now))
        assertNull(EchoMatcher.match("主管今天叫我汇报", "current", listOf(incident), now))
        assertNull(EchoMatcher.match("主管今天没被人责备", "current", listOf(incident), now))
        val message = candidate.copy(experience = "朋友给我发的那条消息，我回过去她一直没答复")
        assertEquals(message, EchoMatcher.match("闺蜜一直已读不回", "current", listOf(message), now))
    }

    @Test fun ranksParaphrasesAcrossDifferentPeopleAndDetails() {
        val scenarios = listOf(
            "交上去的方案被打回来了" to "负责人让我推倒从头写",
            "汇报刚结束就挨了一顿训" to "开会时，组长当着大家的面把我说了一通",
            "发给朋友的那条消息，她看完就没下文了" to "我对象一直没给我回音",
            "朋友说好周末见，出门前她说来不了了" to "闺蜜临时把约好的见面取消了",
            "我这一次期末没过及格线" to "这门课最后还是挂掉了",
            "地铁门在我面前关上，没赶上最后一班" to "公交末班没搭上"
        )
        for ((earlier, today) in scenarios) {
            val evidence = candidate.copy(experience = earlier)
            assertEquals(today, evidence, EchoMatcher.match(today, "current", listOf(evidence), now))
        }
    }

    @Test fun sharedWordsOrFeelingsDoNotOverrideDifferentEvents() {
        val incidents = listOf(
            "组长叫我重写方案，我怀疑自己能力不够" to "领导把我的方案直接否决了，我觉得自己不行",
            "主管训了我一顿" to "我批评了主管的安排",
            "主管训了我一顿" to "主管否认批评过我",
            "主管训了我一顿" to "我怕主管当众批评我",
            "主管把我的稿子打回来了" to "领导说不用把稿子打回去",
            "主管把我的稿子打回来了" to "领导重新写了制度",
            "朋友看完消息一直没回我" to "客户一直没给我答复",
            "朋友看完消息一直没回我" to "朋友今天没回家",
            "朋友看完消息一直没回我" to "我一直没回复朋友",
            "朋友开始不回我的消息" to "朋友在路上，过一会儿再回我消息",
            "公交末班没搭上" to "末班车晚点了，但我还是赶到了"
        )
        for ((earlier, today) in incidents) {
            val evidence = candidate.copy(experience = earlier)
            assertNull(today, EchoMatcher.match(today, "current", listOf(evidence), now))
        }
    }

    @Test fun recognizesSimilarSelfJudgmentsWithTheSameGroundedTopic() {
        val earlier = candidate.copy(experience = "最近交了产品方案，我觉得我没能力把这份工作做好")
        assertEquals(earlier, EchoMatcher.match("部门最近有新安排，我怀疑自己胜任不了这个岗位", "current", listOf(earlier), now))
        assertNull(EchoMatcher.match("我怀疑自己胜任不了这个岗位以外的事情", "current", listOf(earlier.copy(experience = "我觉得自己什么都做不好")), now))
    }

    @Test fun similarRepeatsCanPickTheMostRecentSource() {
        val other = candidate.copy(entryId = "older", time = now - 100L * 86_400_000,
            experience = "负责人把我的方案退回来叫我改")
        val plain = candidate.copy(experience = "组长叫我重写这个方案")
        assertEquals(plain, EchoMatcher.match("领导要求我从头写这个计划", "current", listOf(other, plain), now))
        assertEquals(plain, EchoMatcher.match("领导要求我从头写这个计划", "current", listOf(plain, plain.copy(perspectiveId = "another")), now))
    }

    @Test fun paraphraseOfAConcreteEventCanUseOriginalOnlyHistory() {
        val plain = candidate.copy(experience = "交上去的方案被打回来了", perspectiveId = null)
        assertEquals(plain, EchoMatcher.match("负责人让我推倒从头写", "current", listOf(plain), now))
    }

    @Test fun cannotChooseAnEventWhenDifferentExperiencesTie() {
        val conversation = candidate.copy(experience = "老板训了我一顿")
        val ride = candidate.copy(entryId = "ride", experience = "公交末班没搭上")
        assertNull(EchoMatcher.match("领导批评我了，后来还没赶上末班车", "current", listOf(conversation, ride), now))
    }

    @Test fun canGroundTheLatestEventInAnEarlierTurnWithoutReusingAnEarlierEvent() {
        val earlier = candidate.copy(experience = "朋友看完消息一直没回我")
        val query = "她看完就没下文了"
        val context = "我昨天给闺蜜发了条消息。"
        assertEquals(earlier, EchoMatcher.evaluate(query, "current", listOf(earlier), now, context).evidence)
        assertNull(EchoMatcher.evaluate("嗯", "current", listOf(earlier), now, "$context$query").evidence)
    }


    @Test fun recognizesEverydayParaphrasesAndAvoidsReversedEvents() {
        val old = candidate.copy(experience = "今天开会被领导说了一顿", perspectiveId = null)
        assertEquals(old, EchoMatcher.match("老板当面把我狠狠批了一顿", "current", listOf(old), now))
        assertEquals(old, EchoMatcher.match("又被说了一顿，心里堵得慌", "current", listOf(old), now))
        assertNull(EchoMatcher.match("领导批了我的请假申请", "current", listOf(old), now))
        assertNull(EchoMatcher.match("我在会上批评了老板的提议", "current", listOf(old), now))
        assertNull(EchoMatcher.match("昨天开会心里挺难受的", "current", listOf(old), now))
    }

    @Test fun equallySimilarOccurrencesOfOneEventPreferTheOneWithAReply() {
        val earlier = candidate.copy(experience = "组长叫我重写这个方案")
        val newer = earlier.copy(entryId = "newer", time = now - 1000, perspectiveId = null,
            experience = "交上去的方案被打回来了")
        assertEquals(earlier, EchoMatcher.match("负责人要求我从头写", "current", listOf(newer, earlier), now))
    }

    @Test fun acceptsEverydayParaphrasesWithoutAReply() {
        val pairs = listOf(
            "都下班了还被公司留着赶材料" to "经理又让我晚上留下来接着干活",
            "昨天和室友拌嘴了" to "今天跟我室友吵了一架",
            "投出去的简历没通过筛选" to "又被招聘方刷掉了",
            "最后一班公交没赶上" to "眼看着末班车开走了"
        )
        for ((old, current) in pairs) {
            val source = candidate.copy(experience = old, perspectiveId = null)
            assertEquals(current, source, EchoMatcher.match(current, "current", listOf(source), now))
        }
    }

    @Test fun findsSharedEventDetailsOutsideTheBuiltInEvents() {
        val source = candidate.copy(experience = "昨晚舞蹈排练迟到，老师叫我留下来聊", perspectiveId = null)
        val history = listOf(source)
        assertEquals(source, EchoMatcher.match("今天去舞蹈排练又迟到，被老师叫去单独谈话", "current", history, now))
        assertNull(EchoMatcher.match("这次舞蹈排练没迟到", "current", history, now))
        assertNull(EchoMatcher.match("今天的舞蹈排练让我很开心", "current", history, now))
        assertNull(EchoMatcher.match("我害怕下次舞蹈排练迟到", "current", history, now))
    }

}
