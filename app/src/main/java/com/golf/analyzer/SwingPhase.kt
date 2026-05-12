package com.golf.analyzer

enum class SwingPhase(val displayName: String, val chineseName: String) {
    SETUP          ("Setup",        "准备站姿"),
    ADDRESS        ("Address",      "瞄准球位"),
    TAKEAWAY       ("Takeaway",     "起杆"),
    HALF_BACKSWING ("Half Back",    "半程后挥"),
    TOP            ("Top",          "顶点"),
    TRANSITION     ("Transition",   "过渡"),
    HALF_DOWNSWING ("Half Down",    "半程下挥"),
    IMPACT         ("Impact",       "击球"),
    FOLLOW_THROUGH ("Follow",       "随挥"),
    FINISH         ("Finish",       "收势");

    companion object {
        val ALL = values().toList()
    }
}