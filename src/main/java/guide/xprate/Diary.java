package guide.xprate;

import com.google.gson.JsonArray;
import java.util.function.IntUnaryOperator;
import net.runelite.api.gameval.VarbitID;

/** Completed tiers only. Task counts and reward claims are independent. */
enum Diary
{
    // RuneLite's gameval names for Karamja's first three tiers are ATJUN.
    // They correspond to Varbits.DIARY_KARAMJA_EASY, MEDIUM and HARD.
    KARAMJA("Karamja",
        VarbitID.ATJUN_EASY_DONE, VarbitID.ATJUN_MED_DONE,
        VarbitID.ATJUN_HARD_DONE, VarbitID.KARAMJA_DIARY_ELITE_COMPLETE),
    ARDOUGNE("Ardougne",
        VarbitID.ARDOUGNE_DIARY_EASY_COMPLETE, VarbitID.ARDOUGNE_DIARY_MEDIUM_COMPLETE,
        VarbitID.ARDOUGNE_DIARY_HARD_COMPLETE, VarbitID.ARDOUGNE_DIARY_ELITE_COMPLETE),
    FALADOR("Falador",
        VarbitID.FALADOR_DIARY_EASY_COMPLETE, VarbitID.FALADOR_DIARY_MEDIUM_COMPLETE,
        VarbitID.FALADOR_DIARY_HARD_COMPLETE, VarbitID.FALADOR_DIARY_ELITE_COMPLETE),
    FREMENNIK("Fremennik",
        VarbitID.FREMENNIK_DIARY_EASY_COMPLETE, VarbitID.FREMENNIK_DIARY_MEDIUM_COMPLETE,
        VarbitID.FREMENNIK_DIARY_HARD_COMPLETE, VarbitID.FREMENNIK_DIARY_ELITE_COMPLETE),
    KANDARIN("Kandarin",
        VarbitID.KANDARIN_DIARY_EASY_COMPLETE, VarbitID.KANDARIN_DIARY_MEDIUM_COMPLETE,
        VarbitID.KANDARIN_DIARY_HARD_COMPLETE, VarbitID.KANDARIN_DIARY_ELITE_COMPLETE),
    DESERT("Desert",
        VarbitID.DESERT_DIARY_EASY_COMPLETE, VarbitID.DESERT_DIARY_MEDIUM_COMPLETE,
        VarbitID.DESERT_DIARY_HARD_COMPLETE, VarbitID.DESERT_DIARY_ELITE_COMPLETE),
    LUMBRIDGE("Lumbridge & Draynor",
        VarbitID.LUMBRIDGE_DIARY_EASY_COMPLETE, VarbitID.LUMBRIDGE_DIARY_MEDIUM_COMPLETE,
        VarbitID.LUMBRIDGE_DIARY_HARD_COMPLETE, VarbitID.LUMBRIDGE_DIARY_ELITE_COMPLETE),
    MORYTANIA("Morytania",
        VarbitID.MORYTANIA_DIARY_EASY_COMPLETE, VarbitID.MORYTANIA_DIARY_MEDIUM_COMPLETE,
        VarbitID.MORYTANIA_DIARY_HARD_COMPLETE, VarbitID.MORYTANIA_DIARY_ELITE_COMPLETE),
    VARROCK("Varrock",
        VarbitID.VARROCK_DIARY_EASY_COMPLETE, VarbitID.VARROCK_DIARY_MEDIUM_COMPLETE,
        VarbitID.VARROCK_DIARY_HARD_COMPLETE, VarbitID.VARROCK_DIARY_ELITE_COMPLETE),
    WILDERNESS("Wilderness",
        VarbitID.WILDERNESS_DIARY_EASY_COMPLETE, VarbitID.WILDERNESS_DIARY_MEDIUM_COMPLETE,
        VarbitID.WILDERNESS_DIARY_HARD_COMPLETE, VarbitID.WILDERNESS_DIARY_ELITE_COMPLETE),
    WESTERN("Western Provinces",
        VarbitID.WESTERN_DIARY_EASY_COMPLETE, VarbitID.WESTERN_DIARY_MEDIUM_COMPLETE,
        VarbitID.WESTERN_DIARY_HARD_COMPLETE, VarbitID.WESTERN_DIARY_ELITE_COMPLETE),
    KOUREND("Kourend & Kebos",
        VarbitID.KOUREND_DIARY_EASY_COMPLETE, VarbitID.KOUREND_DIARY_MEDIUM_COMPLETE,
        VarbitID.KOUREND_DIARY_HARD_COMPLETE, VarbitID.KOUREND_DIARY_ELITE_COMPLETE);

    private static final String[] LEVELS = {"Easy", "Medium", "Hard", "Elite"};
    private final String area;
    private final int[] flags;

    Diary(String area, int easy, int medium, int hard, int elite)
    {
        this.area = area;
        flags = new int[]{easy, medium, hard, elite};
    }

    static JsonArray completed(IntUnaryOperator read)
    {
        JsonArray rows = new JsonArray();
        for (Diary diary : values())
        {
            for (int i = 0; i < LEVELS.length; i++)
            {
                if (read.applyAsInt(diary.flags[i]) == 1)
                {
                    rows.add(diary.area + ":" + LEVELS[i]);
                }
            }
        }
        return rows;
    }
}
