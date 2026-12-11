package com.mimo.journal

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mimo.journal.data.Settings
import com.mimo.journal.domain.perspectivePrompt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EchoConversationTest {
    @Test fun similarExperienceShowsSavedLetterBeforeOriginalEvent() = verifyEcho(withReply = true)

    @Test fun similarExperienceWithoutReplyStillSendsALetter() = verifyEcho(withReply = false)

    private fun verifyEcho(withReply: Boolean): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as MimoApplication
        val previousEcho = app.settings.flow.first().echo
        val originalIds = app.repository.entries.first().map { it.id }.toSet()
        val oldEvent = if (withReply) "交上去的方案被打回来了" else "都下班了还被公司留着赶材料"
        val newEvent = if (withReply) "负责人让我推倒从头写" else "经理又让我晚上留下来接着干活"
        val letterWords = "不必为不值得的人伤心"
        val expectedFront = if (withReply) letterWords
            else "那一次，你只记下了发生的事。翻面可以看到当时的原话。"
        val automation = instrumentation.uiAutomation

        fun matchingNode(node: AccessibilityNodeInfo?,
            matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (node == null || matches(node)) return node
            return (0 until node.childCount).firstNotNullOfOrNull { matchingNode(node.getChild(it), matches) }
        }

        fun find(label: String) = matchingNode(automation.rootInActiveWindow) {
            it.text?.toString() == label || it.contentDescription?.toString() == label
        }

        fun await(label: String, findNode: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo {
            val deadline = SystemClock.elapsedRealtime() + 8_000
            do {
                findNode()?.let { return it }
                SystemClock.sleep(100)
            } while (SystemClock.elapsedRealtime() < deadline)
            error("Missing UI element: $label")
        }

        fun click(label: String) {
            await(label) {
                find(label)?.let { node ->
                    generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                }?.takeIf { it.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
            }
        }

        fun launch() {
            app.startActivity(Intent(app, MimoActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            await("记录首页或桌面引导") { find("以后再说") ?: find("此刻，是什么心情？") }
            if (find("以后再说") != null) click("以后再说")
        }

        fun enterText(message: String) {
            val input = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, message)
            }
            await("可输入的文本框") {
                matchingNode(automation.rootInActiveWindow) { it.isEditable && it.isEnabled }
                    ?.takeIf { it.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, input) }
            }
        }

        fun send(mood: String, message: String) {
            click(mood)
            click("想聊一聊")
            await("倾诉页已出现") { find("发生了什么？") }
            enterText(message)
            click("发送")
            await("已发送的原话") { find(message) }
        }

        try {
            assertTrue(Settings().echo)
            app.settings.setEcho(true)
            launch()
            send("烦", oldEvent)
            if (withReply) {
                click("翻一个面")
                await("翻面页的问题") { find(perspectivePrompt) }
                automation.waitForIdle(300, 3000)
                enterText(letterWords)
                click("存下这封信")
                await("寄语已保存") { find("已存好这封信") }
                click("返回倾诉")
            }
            click("就到这里")
            send("空落落", newEvent)
            await("收到来信弹窗") { find("你收到一封来自过去的信") }
            click("拆开信封")
            await("来信正面") { find(expectedFront) }
            assertTrue(find(oldEvent) == null)
            click("翻面看当时发生了什么")
            await("回声原文") { find(oldEvent) }
            val received = app.repository.entries.first().first { it.id !in originalIds }
            assertTrue(received.receivedEchoes.isNotEmpty())
            click("读完了")
            click("就到这里")
            click("回看")
            await("回看搜索") { find("搜索记录") }
            click("空落落")
            await("收到的回声") { find("收到的回声") }
            if (find("查看回声来信") == null) {
                matchingNode(automation.rootInActiveWindow) { it.isScrollable }
                    ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            }
            click("查看回声来信")
            await("回看里的来信") { find(expectedFront) }

            app.settings.setEcho(false)
            assertFalse(app.settings.flow.first().echo)
            launch()
            send("说不清", newEvent)
            click("就到这里")
            val disabledEntry = app.repository.entries.first().first { it.id !in originalIds }
            assertTrue(disabledEntry.receivedEchoes.isEmpty())
        } finally {
            app.repository.entries.first().filter { it.id !in originalIds && it.experience in listOf(oldEvent, newEvent) }
                .forEach { app.repository.delete(it.id) }
            app.settings.setEcho(previousEcho)
        }
    }
}
