package org.pyfold.yolobuds

enum class Link { NoPermission, Off, NoDevice, Away, Connecting, Ready }

interface Coded { val code: Int; val title: String }

enum class Mode(override val code: Int, override val title: String, val icon: Int) : Coded {
    Anc(1, "Шумодав", R.drawable.ic_noise_aware),
    Off(0, "Выключено", R.drawable.ic_hearing_disabled),
    Clear(2, "Прозрачность", R.drawable.ic_hearing),
}

enum class Depth(override val code: Int, override val title: String) : Coded { Light(1, "Лёгкий"), Balanced(0, "Средний"), Deep(2, "Глубокий") }
enum class Air(override val code: Int, override val title: String) : Coded { Plain(0, "Обычная"), Voice(1, "Голоса"), Around(2, "Всё вокруг") }

enum class Sound(override val code: Int, override val title: String) : Coded {
    Standard(0, "Стандарт"), Bass(5, "Басы"), Treble(6, "Высокие"), Voice(1, "Голос"), Own(10, "Свой")
}

enum class Touch(override val code: Int, override val title: String) : Coded {
    Single(4, "Одно касание"), Double(1, "Два касания"), Triple(2, "Три касания"), Hold(3, "Удержание")
}

enum class Act(override val code: Int, override val title: String) : Coded {
    None(8, "Ничего"), Play(1, "Пауза и пуск"), Back(2, "Назад"), Next(3, "Дальше"), Louder(4, "Громче"), Quieter(5, "Тише")
}

enum class HoldAct(override val code: Int, override val title: String) : Coded { Noise(6, "Менять шумодав"), Assistant(0, "Ассистент"), None(8, "Ничего") }

enum class Cycle(override val code: Int, override val title: String) : Coded {
    All(7, "Все три режима"), AncClear(6, "Шумодав и прозрачность"), AncOff(3, "Шумодав и выкл."), ClearOff(5, "Прозрачность и выкл.")
}

inline fun <reified T> coded(code: Int?): T? where T : Enum<T>, T : Coded = enumValues<T>().firstOrNull { it.code == code }

data class Cell(val level: Int, val charging: Boolean)

/** Everything known about the earbuds. A null means they have not told yet. */
data class Buds(
    val link: Link = Link.Away,
    val name: String = "Redmi Buds 5",
    val demo: Boolean = false,
    val left: Cell? = null,
    val right: Cell? = null,
    val case: Cell? = null,
    val mode: Mode? = null,
    val depth: Depth? = null,
    val air: Air? = null,
    val adaptive: Boolean? = null,
    val sound: Sound? = null,
    val curve: List<Int>? = null,
    val taps: Map<Touch, Pair<Int, Int>> = emptyMap(),
    val cycles: Pair<Int, Int>? = null,
    val wear: Boolean? = null,
    val answer: Boolean? = null,
    val dual: Boolean? = null,
    val spatial: Boolean? = null,
    val firmware: String? = null,
    val chip: String? = null,
    /** Bits: 8 left in the ear, 4 right in the ear, 2 left in the case, 1 right in the case. */
    val place: Int? = null,
    /** Settings this model has refused: their rows are hidden. */
    val missing: Set<Int> = emptySet(),
    val finding: Int = 0,
) {
    val ready get() = link == Link.Ready
    val lowest get() = listOfNotNull(left, right).filter { !it.charging }.minOfOrNull { it.level } ?: listOfNotNull(left, right).minOfOrNull { it.level }
    fun has(config: Int) = config !in missing
}
