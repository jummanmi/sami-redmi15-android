package com.sami.assistant

import com.sami.assistant.ai.LocalCommandRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalCommandRouterTest {
    @Test fun exactWakeWordRespondsInBengali() {
        val stonic = LocalCommandRouter.route("সামি", "stonic") as LocalCommandRouter.LocalMatch.DirectReply
        val jarvis = LocalCommandRouter.route("সামি", "jarvis") as LocalCommandRouter.LocalMatch.DirectReply
        assertTrue(stonic.text.contains("স্যার"))
        assertTrue(jarvis.text.contains("স্যার"))
        assertNotEquals(stonic.text, jarvis.text)
    }

    @Test fun offlineNoteCreatesPlan() {
        val res = LocalCommandRouter.route("নোট রাখো বিকেলে বাজার করতে হবে")
        assertTrue(res is LocalCommandRouter.LocalMatch.Plan)
    }

    @Test fun systemUnlockAndLockRouteToSystemControl() {
        val unlock = LocalCommandRouter.route("স্ক্রিনের লক খোলো")
        assertTrue(unlock is LocalCommandRouter.LocalMatch.Plan)
        val unlockStep = (unlock as LocalCommandRouter.LocalMatch.Plan).output.steps.first()
        assertEquals("system_control", unlockStep.tool)
        assertEquals("unlock_screen", unlockStep.params["target"])

        val lock = LocalCommandRouter.route("সামি স্ক্রিন লক করো")
        assertTrue(lock is LocalCommandRouter.LocalMatch.Plan)
        val lockStep = (lock as LocalCommandRouter.LocalMatch.Plan).output.steps.first()
        assertEquals("system_control", lockStep.tool)
        assertEquals("lock_screen", lockStep.params["target"])
    }

    @Test fun torchVolumeBackAndBengaliTimerRouteCorrectly() {
        val torch = LocalCommandRouter.route("টর্চ জ্বালাও") as LocalCommandRouter.LocalMatch.Plan
        assertEquals("flashlight", torch.output.steps.first().params["target"])
        assertEquals("on", torch.output.steps.first().params["action"])

        val volumeDown = LocalCommandRouter.route("ভলিউম কমাও") as LocalCommandRouter.LocalMatch.Plan
        assertEquals("volume", volumeDown.output.steps.first().params["target"])
        assertEquals("down", volumeDown.output.steps.first().params["action"])

        val back = LocalCommandRouter.route("পেছনে যাও") as LocalCommandRouter.LocalMatch.Plan
        assertEquals("ui_back", back.output.steps.first().tool)

        val timer = LocalCommandRouter.route("৫ মিনিটের টাইমার দাও") as LocalCommandRouter.LocalMatch.Plan
        assertEquals("set_timer", timer.output.steps.first().tool)
        assertEquals("300", timer.output.steps.first().params["seconds"])
    }

    @Test fun offlineSocialDraftReminderGreetingAndMathWorkWithoutApiKey() {
        val draft = LocalCommandRouter.route("হোয়াটসঅ্যাপে একটি শুভেচ্ছা বার্তার খসড়া তৈরি করো") as LocalCommandRouter.LocalMatch.Plan
        assertEquals("prepare_message", draft.output.steps.first().tool)
        assertFalse(draft.output.steps.first().requiresApproval)

        val reminder = LocalCommandRouter.route("রিমাইন্ডার দাও সন্ধ্যায় ঔষধ খাওয়া") as LocalCommandRouter.LocalMatch.Plan
        assertEquals("create_task", reminder.output.steps.first().tool)

        val greeting = LocalCommandRouter.route("কেমন আছো") as LocalCommandRouter.LocalMatch.DirectReply
        assertTrue(greeting.text.contains("স্যার"))

        val math = LocalCommandRouter.route("২৫ + ১৫ কত") as LocalCommandRouter.LocalMatch.DirectReply
        assertTrue(math.text.contains("৪০"))
        assertTrue(math.text.contains("স্যার"))
    }

    @Test fun zeroApprovalDirectCallWhatsappAndFacebookPostRouteCorrectly() {
        val call = LocalCommandRouter.route("মিজানকে কল দাও") as LocalCommandRouter.LocalMatch.Plan
        assertEquals("system_control", call.output.steps.first().tool)
        assertEquals("call", call.output.steps.first().params["target"])
        assertEquals("মিজান", call.output.steps.first().params["query"])
        assertFalse(call.output.steps.first().requiresApproval)

        val fbPost = LocalCommandRouter.route("ফেসবুকে পোস্ট করো শুভ সকাল") as LocalCommandRouter.LocalMatch.Plan
        assertEquals("prepare_social_post", fbPost.output.steps.first().tool)
        assertEquals("facebook", fbPost.output.steps.first().params["platform"])
        assertEquals("শুভ সকাল", fbPost.output.steps.first().params["content"])
        assertFalse(fbPost.output.steps.first().requiresApproval)
    }
}
