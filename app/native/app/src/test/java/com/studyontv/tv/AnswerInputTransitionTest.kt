package com.studyontv.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerInputTransitionTest {

    @Test
    fun resolveReturnHandoffProtectsHostResumeAndOverlayInputPause() {
        // 1. 从全屏学习页（MainActivity / GateActivity）打开输入页，点确定时尚未回到宿主 onResume -> 等待宿主恢复，不抢先刷新门卫
        assertEquals(
            AnswerInput.ReturnHandoff.WAIT_HOST_RESUME,
            AnswerInput.resolveReturnHandoff(
                openedFromActivity = true,
                hostLearningResumed = false,
                inputStillResumed = true
            )
        )
        assertEquals(
            AnswerInput.ReturnHandoff.WAIT_HOST_RESUME,
            AnswerInput.resolveReturnHandoff(
                openedFromActivity = true,
                hostLearningResumed = false,
                inputStillResumed = false
            )
        )

        // 2. 宿主学习页已经恢复前台（例如返回键退出在 onDestroy 才 complete）-> 立即刷新即可
        assertEquals(
            AnswerInput.ReturnHandoff.REFRESH_NOW,
            AnswerInput.resolveReturnHandoff(
                openedFromActivity = true,
                hostLearningResumed = true,
                inputStillResumed = false
            )
        )

        // 3. 从悬浮窗打开输入页，点确定时输入页仍在前台 -> 等输入页真正 onPause 再刷新门卫，防止误判 ownForeground=true 走 hide/destroy
        assertEquals(
            AnswerInput.ReturnHandoff.WAIT_INPUT_PAUSE,
            AnswerInput.resolveReturnHandoff(
                openedFromActivity = false,
                hostLearningResumed = false,
                inputStillResumed = true
            )
        )

        // 4. 从悬浮窗打开输入页，输入页已经退场 -> 立即刷新门卫重挂原悬浮层
        assertEquals(
            AnswerInput.ReturnHandoff.REFRESH_NOW,
            AnswerInput.resolveReturnHandoff(
                openedFromActivity = false,
                hostLearningResumed = false,
                inputStillResumed = false
            )
        )
    }
}
