package com.cobbleverse.challenges.client;

/** Trainer's Journey (0fa045b), packed ARGB. The device frame is bundled with Daily Quest. */
final class QuestTheme {
    private QuestTheme() {}

    static final int MILESTONE_GOLD = 0xFFB4771D;
    static final int MILESTONE_GOLD_BACKGROUND = 0xFFFFEDB0;
    static final int OUTLINE = 0xFF153542;
    static final int DISPLAY = 0xFF2F6877;
    static final int HEADER = 0xFF204B5B;
    static final int TAB_IDLE = 0xFF2A5666;
    static final int TAB_HOVER = 0xFF396B7B;
    static final int TAB_SELECTED = 0xFF17667B;
    static final int WHITE = 0xFFECFCFC;
    static final int AQUA = 0xFF89F0EB;
    static final int DISPLAY_MUTED = 0xFFBFE7E5;
    static final int CARD = 0xFFD0EAE5;
    static final int CARD_HOVER = 0xFFE3F6EF;
    static final int CARD_EDGE = 0xFF376674;
    static final int CARD_TEXT = 0xFF183C45;
    static final int CARD_MUTED = 0xFF345862;
    static final int TRACK = 0xFF9DBEBF;
    static final int CLAIM_BUTTON = 0xFF256978;
    static final int CLAIM_HOVER = 0xFF215768;
    static final int COMPLETE = 0xFF207054;
    static final int COMPLETE_BACKGROUND = 0xFFADE2CC;
    static final int SCRIM = 0xAE10242E;
    static final int SHADOW = 0xD0142027;
    static final int CASING = 0xFFB3433F;
    static final int HEADER_LINE = 0xFF589EAA;
    static final int LENS = 0xFF559CAB;
    static final int GOLD_INK = 0xFF784207;
    static final int HIGHLIGHT = 0xFFF0FBF5;
    static final int INACTIVE = 0xFFBDDAD6;
    static final int NEUTRAL = 0xFFC6DDDA;

    enum Tier {
        EASY(0xFF18573F, 0xFFABE0C6, 0xFF348B67),
        NORMAL(0xFF1C5268, 0xFFAADBE8, 0xFF30859E),
        HARD(0xFF793E22, 0xFFF4D1AA, 0xFFAD6541),
        ELITE(0xFF5B3E77, 0xFFDBCDF0, 0xFF8462A5),
        UNKNOWN(CARD_MUTED, NEUTRAL, CARD_EDGE);

        final int ink;
        final int badge;
        final int accent;

        Tier(int ink, int badge, int accent) {
            this.ink = ink;
            this.badge = badge;
            this.accent = accent;
        }
    }
}
