package com.violakrd.workspace.core

/** Words on a coloured ground that lie on a story. [look] is one of the eight colours, [move] one of the server's movements. */
public class StickerIdea internal constructor(public val text: String, public val look: Int, public val move: String)
public class StickerGroup internal constructor(public val name: String, public val stickers: List<StickerIdea>)

private fun group(name: String, vararg stickers: StickerIdea) = StickerGroup(name, stickers.asList())

/** The stickers of the story editor, the same on both phones: `contract/fixtures/story-stickers.json`. */
public val stickerGroups: List<StickerGroup> = listOf(
    group(
        "New",
        StickerIdea("NEW", 0, "beat"), StickerIdea("🔥 HOT", 1, "shake"), StickerIdea("JUST DROPPED", 2, "bounce"),
        StickerIdea("COMING SOON", 5, "float"), StickerIdea("OUT NOW", 4, "beat"), StickerIdea("LIMITED", 2, "swing"),
        StickerIdea("SOLD OUT", 1, "shake"), StickerIdea("SALE", 4, "beat"), StickerIdea("50% OFF", 0, "bounce"),
        StickerIdea("LAST CHANCE", 1, "shake"), StickerIdea("FREE", 7, "bounce"), StickerIdea("TAP HERE 👆", 3, "bounce"),
    ),
    group(
        "Work",
        StickerIdea("BEHIND THE SCENES", 2, "float"), StickerIdea("🎬 ON SET", 1, "swing"), StickerIdea("ACTION!", 0, "shake"),
        StickerIdea("📸 SAY CHEESE", 3, "bounce"), StickerIdea("NEW REEL", 6, "beat"), StickerIdea("NEW LOGO", 5, "spin"),
        StickerIdea("IN PROGRESS", 0, "float"), StickerIdea("DEADLINE ⏰", 4, "shake"), StickerIdea("DONE ✓", 7, "bounce"),
        StickerIdea("APPROVED", 7, "beat"), StickerIdea("TEAM WORK 🤝", 5, "swing"), StickerIdea("COFFEE FIRST ☕", 3, "float"),
    ),
    group(
        "Mood",
        StickerIdea("WOW", 0, "beat"), StickerIdea("LOL 😂", 6, "shake"), StickerIdea("OMG", 1, "shake"),
        StickerIdea("LOVE IT ❤️", 3, "beat"), StickerIdea("SO COOL 😎", 5, "swing"), StickerIdea("YES!", 7, "bounce"),
        StickerIdea("NOPE", 2, "shake"), StickerIdea("GOOD VIBES ✨", 6, "float"), StickerIdea("MOOD", 2, "float"),
        StickerIdea("LET'S GO 🚀", 4, "bounce"), StickerIdea("100% 💯", 0, "beat"), StickerIdea("SLAY 💅", 6, "swing"),
    ),
    group(
        "Every day",
        StickerIdea("GOOD MORNING ☀️", 0, "float"), StickerIdea("GOOD NIGHT 🌙", 5, "float"), StickerIdea("MONDAY", 2, "shake"),
        StickerIdea("FRIDAY 🎉", 6, "bounce"), StickerIdea("WEEKEND", 7, "swing"), StickerIdea("THANK YOU 🙏", 3, "beat"),
        StickerIdea("WELCOME", 5, "swing"), StickerIdea("HAPPY BIRTHDAY 🎂", 6, "bounce"), StickerIdea("CONGRATS 🏆", 0, "bounce"),
        StickerIdea("FOOD TIME 🍕", 4, "swing"), StickerIdea("TRAVEL ✈️", 3, "float"), StickerIdea("GAME ON ⚽", 7, "spin"),
    ),
    group(
        "کوردی",
        StickerIdea("نوێ", 0, "beat"), StickerIdea("دەستخۆش 👏", 7, "bounce"), StickerIdea("سوپاس 🙏", 3, "beat"),
        StickerIdea("پیرۆزە 🎉", 6, "bounce"), StickerIdea("بەیانی باش ☀️", 0, "float"), StickerIdea("شەو باش 🌙", 5, "float"),
        StickerIdea("بەخێربێن", 5, "swing"), StickerIdea("زۆر جوانە 😍", 6, "beat"), StickerIdea("بەم زووانە", 2, "float"),
        StickerIdea("ئەمڕۆ", 1, "shake"), StickerIdea("سبەینێ", 3, "swing"), StickerIdea("تەواو بوو ✓", 7, "bounce"),
        StickerIdea("داشکاندن", 4, "beat"), StickerIdea("ڕۆژێکی خۆش 🌸", 6, "swing"),
    ),
)
