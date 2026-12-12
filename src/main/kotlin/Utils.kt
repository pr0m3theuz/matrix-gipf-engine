package org.example

import org.example.model.nodeCount
import org.jetbrains.kotlinx.multik.api.toNDArray
import org.jetbrains.kotlinx.multik.ndarray.data.D1Array

fun ULong.toBitList(width: Int = nodeCount): D1Array<Int> {
  return this
    .toString(2)
    .padStart(64, '0')
    .map { (it - '0') }
	  .drop(64 - width)
    .toNDArray()
}

data class Quintuple<out A, out B, out C, out D, out E>(
  public val first: A,
  public val second: B,
  public val third: C,
  public val fourth: D,
  public val fifth: D,
)