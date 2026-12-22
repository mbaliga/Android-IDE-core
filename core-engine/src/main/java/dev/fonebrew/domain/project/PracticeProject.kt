package dev.fonebrew.domain.project

/**
 * A tiny project with one failing test, for seeing the agent work before trusting it with a real one. It
 * needs nothing but the shell every Android phone has, so it runs with no network and nothing installed.
 */
object PracticeProject {
    const val NAME = "Practice"
    const val TEST_COMMAND = "sh test.sh"
    const val OBJECTIVE = "The tests fail. Find out why, fix the script and commit."

    val files: Map<String, String> = linkedMapOf(
        "README.md" to """
            |# Practice
            |
            |`price.sh` takes a price and a discount in percent, and prints what is left to pay.
            |
            |    sh price.sh 200 25    # 150
            |
            |Run the tests with `sh test.sh`.
            |""".trimMargin(),
        "price.sh" to """
            |# What is left to pay: price.sh PRICE PERCENT_OFF
            |price=${'$'}1
            |off=${'$'}2
            |echo ${'$'}((price - off))
            |""".trimMargin(),
        "test.sh" to """
            |# Each line: price, percent off, what it should come to
            |failed=0
            |check() {
            |  got=${'$'}(sh price.sh "${'$'}1" "${'$'}2")
            |  if [ "${'$'}got" = "${'$'}3" ]; then
            |    echo "ok: ${'$'}1 with ${'$'}2% off is ${'$'}3"
            |  else
            |    echo "FAILED: ${'$'}1 with ${'$'}2% off should be ${'$'}3, but it said ${'$'}got"
            |    failed=1
            |  fi
            |}
            |check 100 10 90
            |check 200 25 150
            |check 80 50 40
            |check 50 0 50
            |exit ${'$'}failed
            |""".trimMargin(),
    )
}
