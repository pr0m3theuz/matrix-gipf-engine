@file:OptIn(ExperimentalUnsignedTypes::class)

package org.example

import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.Path
import kotlin.random.Random
import kotlin.time.Clock.System.now
import kotlin.time.Duration
import kotlin.time.measureTimedValue
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.example.engine.ExperienceCollector
import org.example.engine.ExperienceCollectorCNN
import org.example.engine.determineWinner
import org.example.engine.evaluateCapturedPieces
import org.example.engine.playerTurn
import org.example.model.*
import org.jetbrains.kotlinx.multik.ndarray.data.NDArray
import org.jetbrains.kotlinx.multik.ndarray.data.get
import org.jetbrains.kotlinx.multik.ndarray.operations.forEach
import org.jetbrains.kotlinx.multik.ndarray.operations.sum
import java.io.File
import kotlin.time.Duration.Companion.minutes

private val logger = io.github.oshai.kotlinlogging.KotlinLogging.logger {}

private const val MAX_TURNS_THRESHOLD = 499

suspend fun main() = coroutineScope {
  val totalGames = 110
  val cores = Runtime.getRuntime().availableProcessors()
  val dispatcher = Dispatchers.Default.limitedParallelism((cores - 2).coerceAtLeast(1))
  val completed = AtomicInteger(0)
  val failed = AtomicInteger(0)
  val startTime = System.currentTimeMillis()

  val baseSeed = System.currentTimeMillis()

  println("Generate Games MCTS")
  println("Total Games: $totalGames")
  println("Cores: $cores")
  println("Start Time: $startTime")

  val (jobs: List<Deferred<Any?>>, elapsedMs: Duration) =
      measureTimedValue {
        (1..totalGames).map { gameId ->
          async(dispatcher) {
            val gameSeed = deriveSeed(baseSeed, gameId)
            try {
              val collectors = playOneGame(gameId, gameSeed)
              val n = completed.incrementAndGet()
              if (n % 10 == 0) {
                val secs = (System.currentTimeMillis() - startTime) / 1000.0
                val rate = n / secs
                val etaSecs = ((totalGames - n) / rate).toLong()
                logger.info {
                  "Completed $n/$totalGames (${"%.2f".format(rate)} games/sec, ETA ${etaSecs}s)"
                }
              }
              collectors
            } catch (e: Exception) {
              failed.incrementAndGet()
              logger.info { "Game $gameId failed: ${e.message}" }
            }
          }
        }
      }

  val experiences = jobs.awaitAll()

  val allExperiences = experiences
    .filterIsInstance<ExperienceCollector>()
    .reduce { acc, buffer -> acc + buffer }

  val stateBuffer = allExperiences.toBuffer()

//  allExperiences.save(agent = "MCTS", games = totalGames.toString())

  //  val agentOneExperiences = experiences.filterIsInstance<List<ExperienceCollector>>().map {
  // it[1] }
  //  val agentTwoExperiences = experiences.filterIsInstance<List<ExperienceCollector>>().map {
  // it[2] }

  // .reduce { acc, buffer -> acc + buffer }
  //
  stateBuffer.serialize(
      Path(
          "state_experience_gnn_mcts_${totalGames}_games_${
              now().toString().replace(
                ":",
                "-",
              )
            }.h5",
      ),
  )

  logger.info {
    "Done. ${completed.get()} succeeded, ${failed.get()} failed, ${(System.currentTimeMillis() - startTime)/1000.0}s elapsed."
  }
}

fun playOneGame(gameId: Int, seed: Long): ExperienceCollector? {
  val rng = Random(seed)

  val timeOfFirstMove = System.currentTimeMillis()

  var gameState: State =
      initializeState(
          whitePlayer =
              Player(
                  name = PlayerName.WHITE,
                  model = Model.MCTS,
                  enableFPU = true,
                  enablePW = true,
                  iterations = 5000,
              ),
          blackPlayer =
              Player(
                  name = PlayerName.BLACK,
                  model = Model.MCTS,
                  enableFPU = true,
                  enablePW = true,
                  iterations = 5000,
              ),
      )

  var turn = 0
  var playerWhoMadeTheLastMove: Player? = null

  try {
    while (!evaluateCapturedPieces(gameState) && !Thread.interrupted()) {
    turn++
    gameState.turnMoves[turn] = mutableListOf()

    if (evaluateCapturedPieces(gameState)) break

    gameState = runBlocking {
      playerTurn(gameState, turn, rng)
    }

    gameState.assertPieceCount(EXPECTED_TOTAL, MAXIMUM_PIECES)

      if (gameState.turnMoves.size > 2) {
        gameState.turnMoves.keys
          .toList()
          .takeLast(1)
          .any { turns ->
            gameState.turnMoves[turns].isNullOrEmpty()
          }
          .let { if (it) break }
      }

      check(value = turn <= MAX_TURNS_THRESHOLD) {
        "Safety guard triggered: Exceeded maximum turn threshold of $MAX_TURNS_THRESHOLD. Turns: $turn"
      }

      check(System.currentTimeMillis() < timeOfFirstMove.plus(15.minutes.inWholeMilliseconds)) {
        "Safety guard triggered: Exceeded maximum time threshold of 15 minutes exceeded."
      }

      playerWhoMadeTheLastMove = gameState.currentPlayer
      gameState = gameState.rotatePlayers()

      check(gameState.currentPlayer.name != gameState.nextPlayer.name) {
        "Turn rotation failure in game $gameId"
      }
    }
  } catch (e: Throwable) {
    dumpCrashState(gameId, seed, turn, gameState, e)
    throw e
  }

  val winner =
      determineWinner(
              gameState.currentPlayer,
              gameState.nextPlayer,
              playerWhoMadeTheLastMove,
              state = gameState,
              printStatement = false, // turn this off in batch runs
          )
          ?.winner

  when (winner?.name) {
    gameState.currentPlayer.name -> {
      gameState.currentPlayer.collector?.endEpisode(1)
      gameState.nextPlayer.collector?.endEpisode(-1)
    }
    gameState.nextPlayer.name -> {
      gameState.nextPlayer.collector?.endEpisode(1)
      gameState.currentPlayer.collector?.endEpisode(-1)
    }
    else -> {}
  }

  // IMPORTANT: unique identifier per game so parallel saves don't clobber each other
  //  gameState.collector?.saveCurrentEpisodes(agent = "mcts", games = gameId.toString())
  gameState.collector?.endEpisode(0)
  return gameState.collector

  //  return listOf<ExperienceCollector?>(
  //      gameState.collector,
  //      gameState.currentPlayer.collector,
  //      gameState.nextPlayer.collector,
  //  )
}

fun playOneGameCNN(gameId: Int, seed: Long): ExperienceCollectorCNN? {
  val rng = Random(seed)

  val timeOfFirstMove = System.currentTimeMillis()

  var gameState: State =
      initializeState(
          whitePlayer =
              Player(
                  name = PlayerName.WHITE,
                  model = Model.MCTS,
                  enableFPU = true,
                  enablePW = true,
                  iterations = 5000,
              ),
          blackPlayer =
              Player(
                  name = PlayerName.BLACK,
                  model = Model.MCTS,
                  enableFPU = true,
                  enablePW = true,
                  iterations = 5000,
              ),
      )
  var turn = 0
  var playerWhoMadeTheLastMove: Player? = null

  try {
    while (!evaluateCapturedPieces(gameState) && !Thread.interrupted()) {
    turn++
    gameState.turnMoves[turn] = mutableListOf()

    if (evaluateCapturedPieces(gameState)) break

    gameState = runBlocking {
      playerTurn(gameState, turn, rng)
    }

    gameState.assertPieceCount(EXPECTED_TOTAL, MAXIMUM_PIECES)

    if (gameState.turnMoves.size > 2) {
      gameState.turnMoves.keys
        .toList()
        .takeLast(1)
        .any { turns ->
          gameState.turnMoves[turns].isNullOrEmpty()
        }
        .let { if (it) break }
    }

    check(value = turn <= MAX_TURNS_THRESHOLD) {
      "Safety guard triggered: Exceeded maximum turn threshold of $MAX_TURNS_THRESHOLD. Turns: $turn"
    }

    check(System.currentTimeMillis() < timeOfFirstMove.plus(15.minutes.inWholeMilliseconds)) {
      "Safety guard triggered: Exceeded maximum time threshold of 15 minutes exceeded."
    }

    playerWhoMadeTheLastMove = gameState.currentPlayer
    gameState = gameState.rotatePlayers()

    check(gameState.currentPlayer.name != gameState.nextPlayer.name) {
      "Turn rotation failure in game $gameId"
    }
  }
} catch (e: Throwable) {
  dumpCrashState(gameId, seed, turn, gameState, e)
  throw e
}

  val winner =
      determineWinner(
              gameState.currentPlayer,
              gameState.nextPlayer,
              playerWhoMadeTheLastMove,
              state = gameState,
              printStatement = false, // turn this off in batch runs
          )
          ?.winner

  when (winner?.name) {
    gameState.currentPlayer.name -> {
      gameState.currentPlayer.collectorCNN?.endEpisode(1)
      gameState.nextPlayer.collectorCNN?.endEpisode(-1)
    }
    gameState.nextPlayer.name -> {
      gameState.nextPlayer.collectorCNN?.endEpisode(1)
      gameState.currentPlayer.collectorCNN?.endEpisode(-1)
    }
    else -> {}
  }

  // IMPORTANT: unique identifier per game so parallel saves don't clobber each other
  //  gameState.collectorCNN?.saveCurrentEpisodes(agent = "mcts", games = gameId.toString())
  gameState.collectorCNN?.endEpisode(0)
  return gameState.collectorCNN

  //  return listOf<ExperienceCollector?>(
  //      gameState.collectorCNN,
  //      gameState.currentPlayer.collectorCNN,
  //      gameState.nextPlayer.collectorCNN,
  //  )
}

private const val FAILURES_DIR = "output/failures"
private const val FAILURES_LOG = "output/failures.jsonl"

private fun dumpCrashState(gameId: Int, seed: Long, turn: Int, gameState: State, e: Throwable) {
  val file = File(FAILURES_DIR, "game_${gameId}_seed_${seed}_state.json")
  try {
    file.writeText(Json.encodeToString(gameState))
  } catch (serializationFailure: Exception) {
    // If the state itself can't serialize (e.g. mid-mutation), at least note that.
    file.writeText("Could not serialize gameState: ${serializationFailure.message}")
  }
  logger.error { "Crash at turn $turn in game $gameId — state dumped to $file" }
}
