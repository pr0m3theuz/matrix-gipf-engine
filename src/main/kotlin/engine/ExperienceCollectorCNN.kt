package org.example.engine

import io.jhdf.HdfFile
import io.jhdf.api.WritableGroup
import org.jetbrains.kotlinx.multik.api.io.writeNPZ
import org.jetbrains.kotlinx.multik.api.mk
import org.jetbrains.kotlinx.multik.api.ndarray
import org.jetbrains.kotlinx.multik.api.zeros
import org.jetbrains.kotlinx.multik.ndarray.data.D1Array
import org.jetbrains.kotlinx.multik.ndarray.data.D2
import org.jetbrains.kotlinx.multik.ndarray.data.D2Array
import org.jetbrains.kotlinx.multik.ndarray.data.D3
import org.jetbrains.kotlinx.multik.ndarray.data.D3Array
import org.jetbrains.kotlinx.multik.ndarray.data.D4
import org.jetbrains.kotlinx.multik.ndarray.data.D4Array
import org.jetbrains.kotlinx.multik.ndarray.data.DN
import org.jetbrains.kotlinx.multik.ndarray.data.NDArray
import org.jetbrains.kotlinx.multik.ndarray.data.get
import org.jetbrains.kotlinx.multik.ndarray.data.set
import org.jetbrains.kotlinx.multik.ndarray.operations.plus
import org.jetbrains.kotlinx.multik.ndarray.operations.toIntArray
import java.io.File
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.time.Clock

data class ExperienceCollectorCNN(
    // list of episodes<game states per episode<features & nodes>>
	val states: MutableList<List<D3Array<Int>>> = mutableListOf(),
	val actions: MutableList<List<D2Array<Int>>> = mutableListOf(),
	val globalStates: MutableList<List<D1Array<Float>>> = mutableListOf(),
	val rewards: MutableList<List<Int>> = mutableListOf(),
	val currentEpisodeStates: MutableList<D3Array<Int>> = mutableListOf(),
	val currentEpisodeActions: MutableList<D2Array<Int>> = mutableListOf(),
	val currentEpisodeGlobalStates: MutableList<D1Array<Float>> = mutableListOf(),
) {
  fun beginEpisode() {}

  operator fun plus(other: ExperienceCollectorCNN): ExperienceCollectorCNN {
    return ExperienceCollectorCNN(
        states = (this.states + other.states).toMutableList(),
        actions = (this.actions + other.actions).toMutableList(),
        globalStates = (this.globalStates + other.globalStates).toMutableList(),
        rewards = (this.rewards + other.rewards).toMutableList(),
    )
  }

  fun endEpisode(reward: Int) {
    states.add(currentEpisodeStates.toList())
    actions.add(currentEpisodeActions.toList())
    globalStates.add(currentEpisodeGlobalStates.toList())
    rewards.add(List<Int>(currentEpisodeStates.size) { reward })

    currentEpisodeStates.clear()
    currentEpisodeActions.clear()
    currentEpisodeGlobalStates.clear()
  }

  // action is the possibleBitMove.targetBit.toBitList() or retrievedCapturedPiecesBit
  // sum.toBitList()
  fun recordDecision(state: D3Array<Int>, action: D2Array<Int>, globalState: D1Array<Float>) {
    currentEpisodeStates.add(state)
    currentEpisodeActions.add(action)
    currentEpisodeGlobalStates.add(globalState)
  }

  fun save(agent: String, games: String) {
    mk.writeNPZ(
	    Path("training_data/cnn_experience_${agent}_${games}_${Clock.System.now().toString().replace(":", "-")}.npz"),
        states.fromD5toD4Array(),
        actions.fromD4toD3Array(),
//        rewards.toPaddedD2Array(),
    )
  }

  fun saveCurrentEpisodes(agent: String, games: String) {
    mk.writeNPZ(
	    Path("experience_${agent}_${games}_${Clock.System.now().toString().replace(":", "-")}.npz"),
        padStatesCNN(currentEpisodeStates, currentEpisodeStates.size),
        padActionsCNN(currentEpisodeActions, currentEpisodeActions.size),
        padGlobalStates(currentEpisodeGlobalStates, currentEpisodeGlobalStates.size),
    )
  }

  fun toBuffer(): ExperienceBufferCNN {
    return ExperienceBufferCNN(
        states.fromD5toD4Array(),
        actions.fromD4toD3Array(),
        globalStates.fromD3toFloatD2Array(),
        rewards.toD1Array(),
    )
  }
}

private fun List<List<NDArray<Int, D3>>>.fromD5toD4Array(): NDArray<Int, D4> {

  val d1 = this.size // games
  val maxD2 = this.maxOf { it.size } // turns
  val d3 = this[0][0].shape[0] // features
  val d4 = this[0][0].shape[1] // rows
  val d5 = this[0][0].shape[2] // columns

  val totalTurns = this.sumOf { it.size }
  var turnCount = 0

  val padded = mk.zeros<Int>(totalTurns, d3, d4, d5)

  for (i in this.indices) {
    for (j in this[i].indices) {
      val features = this[i][j]
//      for (k in 0 until d3) {
//        for (l in 0 until d4) {
//          for (m in 0 until d5) {
            padded[turnCount] = features
//          }
//        }
//      }
      turnCount += 1
    }
  }
  return padded
}

private fun List<List<NDArray<Int, D2>>>.fromD4toD3Array(): NDArray<Int, D3> {

  val games = this.size // games
  val turns = this.maxOf { it.size } // turns
  val rows = this[0][0].shape[0] // rows
  val columns = this[0][0].shape[1] // columns

  val totalTurns = this.sumOf { it.size }
  var turnCount = 0

  val padded = mk.zeros<Int>(totalTurns, rows, columns)

  for (i in this.indices) {
    for (j in this[i].indices) {
      val moves = this[i][j]
//      for (k in 0 until d3) {
//        for (l in 0 until d4) {
//          for (m in 0 until d5) {
      padded[turnCount] = moves
//          }
//        }
//      }
      turnCount += 1
    }
  }
  return padded
}

fun List<List<D1Array<Float>>>.fromD3toFloatD2Array(paddingValue: Int = 0): D2Array<Float> {
  val games = this.size // games
  val maxD2 = this.maxOf { it.size } // turns
  val d3 = this[0][0].shape[0] // global state for each turn

  val totalTurns = this.sumOf { it.size }
  var turnCount = 0

  val padded = mk.zeros<Float>(totalTurns, d3)

  for (i in this.indices) {
    for (j in this[i].indices) {
      val matrix = this[i][j]
//      for (k in 0 until d3) {
        padded[turnCount] = matrix
//      }
      turnCount += 1
    }
  }
  return padded
}

fun padStatesCNN(
	states: List<D3Array<Int>>,
	targetLength: Int,
	padValue: Int = 0,
): D4Array<Int> {
  require(states.isNotEmpty()) { "states must not be empty to infer row/col dims" }
  require(targetLength >= states.size) {
    "targetLength ($targetLength) must be >= states.size (${states.size})"
  }

  val featureCount = states.first().shape[0] // number of features
  val rows = states.first().shape[1] // number of rows on the board
  val cols = states.first().shape[2] // number of columns on the board
  val flat = IntArray(targetLength * featureCount * rows * cols) { padValue }

  var idx = 0
  for (t in 0 until targetLength) {
    if (t < states.size) {
      val frame = states[t]
      require(frame.shape[0] == featureCount && frame.shape[1] == rows && frame.shape[2] == cols) {
        "All states must share the same shape; expected [$featureCount, $rows, $cols] but got " +
            "[${frame.shape[0]}, ${frame.shape[1]}, ${frame.shape[2]}] at index $t"
      }
      for (feature in 0 until featureCount) {
        for (r in 0 until rows) {
          for (c in 0 until cols) {
            flat[idx++] = frame[feature, r, c]
          }
        }
      }
    } else {
      idx += rows * cols // already padValue, just advance
    }
  }

  return mk.ndarray(flat, targetLength, featureCount, rows, cols)
}

/**
 * Pads a single episode's list of 1D actions into a fixed-length D2Array of shape
 * [targetLength, actionDim]. Extra timesteps beyond the list's length are filled with padValue.
 */
fun padActionsCNN(
	actions: List<D2Array<Int>>,
	targetLength: Int,
	padValue: Int = 0,
): D3Array<Int> {
  require(actions.isNotEmpty()) { "actions must not be empty to infer action dim" }
  require(targetLength >= actions.size) {
    "targetLength ($targetLength) must be >= actions.size (${actions.size})"
  }

  val rows = actions.first().shape[0]
  val cols = actions.first().shape[1]

  val flat = IntArray(targetLength * rows * cols) { padValue }

  var idx = 0
  for (t in 0 until targetLength) {
    if (t < actions.size) {
      val action = actions[t]
      require(action.shape[0] == rows) {
        "All actions must share the same dim; expected [$rows, $cols] but got " +
            "[${action.shape[0]}, ${action.shape[1]}] at index $t"
      }
      for (r in 0 until rows) {
        for (c in 0 until cols) {
          flat[idx++] = action[r, c]
        }
      }
    } else {
      idx += rows
    }
  }

  return mk.ndarray(flat, targetLength, rows, cols)
}

data class ExperienceBufferCNN(
	val states: NDArray<Int, D4>,
	val actions: NDArray<Int, D3>,
	val globalStates: D2Array<Float>,
	val rewards: D1Array<Int>,
) {
  /** Serializes this [ExperienceBuffer] to an HDF5 file at [path]. */
  fun serialize(path: Path) {
    File("training_data").mkdirs()
    val file = File("training_data", path.toString())
    if (!file.exists()) {
      file.createNewFile()
    }

    HdfFile.write(file.toPath()).use { hdfFile ->
      val experience: WritableGroup = hdfFile.putGroup("experience")

      experience.putDataset("states", states.toNested4D())
      experience.putDataset("actions", actions.toNested3D())
      experience.putDataset("globalStates", globalStates.toNested2DFloat())
      experience.putDataset("rewards", rewards.toD1Array())
    }
  }

  operator fun plus(other: ExperienceBufferCNN): ExperienceBufferCNN {
    return ExperienceBufferCNN(
        states = this.states + other.states,
        actions = this.actions + other.actions,
        globalStates = this.globalStates + other.globalStates,
        rewards = this.rewards + other.rewards,
    )
  }

  fun load(path: Path): ExperienceBufferCNN {
    HdfFile(path).use { hdfFile ->
      val statesDs = hdfFile.getDatasetByPath("/experience/states")
      val actionsDs = hdfFile.getDatasetByPath("/experience/actions")
      val globalStatesDs = hdfFile.getDatasetByPath("/experience/globalStates")
      val rewardsDs = hdfFile.getDatasetByPath("/experience/rewards")

      @Suppress("UNCHECKED_CAST")
      val states = (statesDs.data as Array<Array<Array<IntArray>>>).toD4Array()
      @Suppress("UNCHECKED_CAST")
      val actions = (actionsDs.data as Array<Array<IntArray>>).toD3Array()
      @Suppress("UNCHECKED_CAST")
      val globalStates = (globalStatesDs.data as Array<FloatArray>).toD2ArrayFloat()
      @Suppress("UNCHECKED_CAST") val rewards = (rewardsDs.data as IntArray).toD1Array()

      return ExperienceBufferCNN(states, actions, globalStates, rewards)
    }
  }

  // --- multik -> native nested array (for writing) ---

  private fun NDArray<Int, DN>.toNested5D(): Array<Array<Array<Array<IntArray>>>> {
    val (d0, d1, d2, d3, d4) = shape
    return Array(d0) { i ->
      Array(d1) { j ->
        Array(d2) { k ->
          Array(d3) { l ->
            IntArray(d4) { m ->
              this[i, j, k, l, m]
            }
          }
        }
      }
    }
  }

  private fun D4Array<Int>.toNested4D(): Array<Array<Array<IntArray>>> {
    val (d0, d1, d2, d3) = shape
    return Array(d0) { i ->
      Array(d1) { j -> Array(d2) { k -> IntArray(d3) { l -> this[i, j, k, l] } } }
    }
  }

  private fun D3Array<Int>.toNested3D(): Array<Array<IntArray>> {
    val (d0, d1, d2) = shape
    return Array(d0) { i -> Array(d1) { j -> IntArray(d2) { k -> this[i, j, k] } } }
  }

  private fun D3Array<Float>.toNested3DFloat(): Array<Array<FloatArray>> {
    val (d0, d1, d2) = shape
    return Array(d0) { i -> Array(d1) { j -> FloatArray(d2) { k -> this[i, j, k] } } }
  }

  private fun D2Array<Float>.toNested2DFloat(): Array<FloatArray> {
    val (d0, d1) = shape
    return Array(d0) { i -> FloatArray(d1) { j -> this[i, j] } }
  }

  private fun D1Array<Int>.toD1Array(): IntArray {
    return this.toIntArray()
  }

  // --- native nested array -> multik (for reading) ---
  private fun Array<Array<Array<Array<IntArray>>>>.toD5Array(): NDArray<Int, DN> {
    val d0 = size
    val d1 = this[0].size
    val d2 = this[0][0].size
    val d3 = this[0][0][0].size
    val d4 = this[0][0][0][0].size
    val flat = IntArray(d0 * d1 * d2 * d3 * d4)
    var idx = 0
    for (i in 0 until d0) for (j in 0 until d1) for (k in 0 until d2) for (l in
        0 until d3) for (m in 0 until d4) {
      flat[idx++] = this[i][j][k][l][m]
    }
    return mk.ndarray(flat, d0, d1, d2, d3, d4)
  }

  private fun Array<Array<Array<IntArray>>>.toD4Array(): D4Array<Int> {
    val d0 = size
    val d1 = this[0].size
    val d2 = this[0][0].size
    val d3 = this[0][0][0].size
    val flat = IntArray(d0 * d1 * d2 * d3)
    var idx = 0
    for (i in 0 until d0) for (j in 0 until d1) for (k in 0 until d2) for (l in 0 until d3) {
      flat[idx++] = this[i][j][k][l]
    }
    return mk.ndarray(flat, d0, d1, d2, d3)
  }

  private fun Array<Array<IntArray>>.toD3Array(): D3Array<Int> {
    val d0 = size
    val d1 = this[0].size
    val d2 = this[0][0].size
    val flat = IntArray(d0 * d1 * d2)
    var idx = 0
    for (i in 0 until d0) for (j in 0 until d1) for (k in 0 until d2) {
      flat[idx++] = this[i][j][k]
    }
    return mk.ndarray(flat, d0, d1, d2)
  }

  private fun Array<FloatArray>.toD2ArrayFloat(): D2Array<Float> {
    val d0 = size
    val d1 = this[0].size

    val flat = FloatArray(d0 * d1)

    var idx = 0
    for (i in 0 until d0) for (j in 0 until d1) {
      flat[idx++] = this[i][j]
    }
    return mk.ndarray(flat, d0, d1)
  }

  private fun IntArray.toD1Array(): D1Array<Int> {
    return mk.ndarray(this)
  }
}