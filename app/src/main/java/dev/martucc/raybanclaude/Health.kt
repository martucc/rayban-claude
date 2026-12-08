package dev.martucc.raybanclaude

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.aggregate.AggregationResult
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.reflect.KClass

/**
 * Ponte con Health Connect: legge (solo legge) i dati di salute che il telefono raccoglie da
 * Samsung Health, orologio, bilancia e app di allenamento, e li riassume per Claude.
 */
class Health(context: Context) {
  private val ctx = context.applicationContext
  private val zone get() = ZoneId.systemDefault()

  fun status(): Int = HealthConnectClient.getSdkStatus(ctx)

  val available: Boolean
    get() = status() == HealthConnectClient.SDK_AVAILABLE

  private val client by lazy { HealthConnectClient.getOrCreate(ctx) }

  suspend fun granted(): Set<String> =
      if (!available) emptySet() else runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())

  suspend fun connected(): Boolean = granted().any { it in READ_PERMISSIONS }

  private fun has(granted: Set<String>, k: KClass<out Record>) = HealthPermission.getReadPermission(k) in granted

  /**
   * Riassunto testuale per [types] (o tutto) tra [from] e [to] (giorni locali, inclusi).
   */
  suspend fun report(types: Set<String>, from: LocalDate, to: LocalDate): String {
    if (!available) return "Health Connect non e' disponibile su questo telefono."
    val g = granted()
    if (g.none { it in READ_PERMISSIONS }) {
      return "Health Connect non e' collegato: va autorizzato da Impostazioni dell'app, \"Collega Health Connect\"."
    }
    val all = types.isEmpty() || "tutto" in types || "riepilogo" in types
    fun want(t: String) = all || t in types
    val start = from.atStartOfDay(zone).toInstant()
    val end = minOf(to.plusDays(1).atStartOfDay(zone).toInstant(), Instant.now())
    val range = TimeRangeFilter.between(start, end)
    val days = Duration.between(start, end).toDays().coerceAtLeast(0) + 1
    val out = StringBuilder()
    val df = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)
    val tf = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)
    fun line(s: String) = out.appendLine(s)
    fun fmt(x: Double, d: Int = 0) = String.format(Locale.ITALY, "%.${d}f", x)

    line("Periodo: ${df.format(from)} - ${df.format(to)}")

    // --- Totali e medie del periodo (aggregati: tengono conto dei doppioni tra app).
    val metrics = mutableSetOf<AggregateMetric<*>>()
    if (want("passi") && has(g, StepsRecord::class)) metrics += StepsRecord.COUNT_TOTAL
    if (want("attivita") && has(g, DistanceRecord::class)) metrics += DistanceRecord.DISTANCE_TOTAL
    if (want("attivita") && has(g, FloorsClimbedRecord::class)) metrics += FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL
    if (want("calorie") && has(g, ActiveCaloriesBurnedRecord::class)) metrics += ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL
    if (want("calorie") && has(g, TotalCaloriesBurnedRecord::class)) metrics += TotalCaloriesBurnedRecord.ENERGY_TOTAL
    if (want("battito") && has(g, HeartRateRecord::class)) {
      metrics += HeartRateRecord.BPM_AVG
      metrics += HeartRateRecord.BPM_MIN
      metrics += HeartRateRecord.BPM_MAX
    }
    if (want("battito") && has(g, RestingHeartRateRecord::class)) metrics += RestingHeartRateRecord.BPM_AVG
    if (want("sonno") && has(g, SleepSessionRecord::class)) metrics += SleepSessionRecord.SLEEP_DURATION_TOTAL
    if (want("allenamenti") && has(g, ExerciseSessionRecord::class)) metrics += ExerciseSessionRecord.EXERCISE_DURATION_TOTAL
    if (want("acqua") && has(g, HydrationRecord::class)) metrics += HydrationRecord.VOLUME_TOTAL
    if (want("alimentazione") && has(g, NutritionRecord::class)) {
      metrics += NutritionRecord.ENERGY_TOTAL
      metrics += NutritionRecord.PROTEIN_TOTAL
      metrics += NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL
      metrics += NutritionRecord.TOTAL_FAT_TOTAL
    }
    if (metrics.isNotEmpty()) {
      val r = runCatching { client.aggregate(AggregateRequest(metrics, range)) }.onFailure { Log.w(TAG, "aggregate", it) }.getOrNull()
      if (r != null) {
        line("Totali del periodo:")
        describe(r, days, ::line, ::fmt)
      }
      // Giorno per giorno se il periodo e' lungo (max 31 giorni).
      if (days in 2L..31L) {
        val daily =
            metrics.filter {
              it == StepsRecord.COUNT_TOTAL ||
                  it == SleepSessionRecord.SLEEP_DURATION_TOTAL ||
                  it == ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL ||
                  it == RestingHeartRateRecord.BPM_AVG
            }.toSet()
        if (daily.isNotEmpty()) {
          val rows =
              runCatching {
                    client.aggregateGroupByPeriod(
                        AggregateGroupByPeriodRequest(
                            daily,
                            TimeRangeFilter.between(
                                LocalDateTime.of(from, java.time.LocalTime.MIN),
                                LocalDateTime.ofInstant(end, zone),
                            ),
                            Period.ofDays(1),
                        )
                    )
                  }
                  .getOrNull()
          if (!rows.isNullOrEmpty()) {
            line("Giorno per giorno:")
            rows.forEach { p ->
              val parts = mutableListOf<String>()
              p.result[StepsRecord.COUNT_TOTAL]?.let { parts += "$it passi" }
              p.result[SleepSessionRecord.SLEEP_DURATION_TOTAL]?.let { parts += "sonno ${hm(it)}" }
              p.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.let { parts += "${fmt(it.inKilocalories)} kcal attive" }
              p.result[RestingHeartRateRecord.BPM_AVG]?.let { parts += "riposo $it bpm" }
              if (parts.isNotEmpty()) line("- ${df.format(p.startTime.toLocalDate())}: ${parts.joinToString(", ")}")
            }
          }
        }
      }
    }

    // --- Sonno: notti con orari e fasi.
    if (want("sonno") && has(g, SleepSessionRecord::class)) {
      // La notte "di oggi" inizia ieri sera.
      val sleepRange = TimeRangeFilter.between(start.minus(Duration.ofHours(8)), end)
      val nights = read(SleepSessionRecord::class, sleepRange).sortedBy { it.startTime }.takeLast(14)
      if (nights.isNotEmpty()) {
        line("Notti:")
        nights.forEach { n ->
          val st = n.startTime.atZone(zone)
          val en = n.endTime.atZone(zone)
          val stages = n.stages.groupBy { it.stage }.mapValues { (_, l) -> l.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() } }
          val s =
              listOfNotNull(
                      stages[SleepSessionRecord.STAGE_TYPE_DEEP]?.let { "profondo ${it}m" },
                      stages[SleepSessionRecord.STAGE_TYPE_REM]?.let { "REM ${it}m" },
                      stages[SleepSessionRecord.STAGE_TYPE_LIGHT]?.let { "leggero ${it}m" },
                      stages[SleepSessionRecord.STAGE_TYPE_AWAKE]?.let { "sveglio ${it}m" },
                  )
                  .joinToString(", ")
          line("- ${df.format(st)} ${tf.format(st)}-${tf.format(en)} (${hm(Duration.between(n.startTime, n.endTime))})" + if (s.isNotEmpty()) ": $s" else "")
        }
      }
    }

    // --- Allenamenti.
    if (want("allenamenti") && has(g, ExerciseSessionRecord::class)) {
      val ex = read(ExerciseSessionRecord::class, range).sortedBy { it.startTime }.takeLast(30)
      if (ex.isNotEmpty()) {
        line("Allenamenti:")
        ex.forEach { e ->
          val st = e.startTime.atZone(zone)
          val name = e.title?.takeIf { it.isNotBlank() } ?: exerciseName(e.exerciseType)
          line("- ${df.format(st)} ${tf.format(st)}: $name, ${hm(Duration.between(e.startTime, e.endTime))}")
        }
      }
    }

    // --- Misure puntuali: ultimo valore (anche prima del periodo) e media nel periodo.
    val longRange = TimeRangeFilter.between(minOf(start, Instant.now().minus(Duration.ofDays(90))), end)
    if (want("peso") && has(g, WeightRecord::class)) {
      read(WeightRecord::class, longRange).maxByOrNull { it.time }?.let {
        line("Peso: ${fmt(it.weight.inKilograms, 1)} kg (${df.format(it.time.atZone(zone))})")
      }
    }
    if (want("peso") && has(g, BodyFatRecord::class)) {
      read(BodyFatRecord::class, longRange).maxByOrNull { it.time }?.let {
        line("Grasso corporeo: ${fmt(it.percentage.value, 1)}% (${df.format(it.time.atZone(zone))})")
      }
    }
    if (want("peso") && has(g, HeightRecord::class)) {
      read(HeightRecord::class, TimeRangeFilter.before(end)).maxByOrNull { it.time }?.let {
        line("Altezza: ${fmt(it.height.inMeters * 100)} cm")
      }
    }
    if (want("pressione") && has(g, BloodPressureRecord::class)) {
      read(BloodPressureRecord::class, longRange).sortedBy { it.time }.takeLast(5).forEach {
        line("Pressione ${df.format(it.time.atZone(zone))} ${tf.format(it.time.atZone(zone))}: ${fmt(it.systolic.inMillimetersOfMercury)}/${fmt(it.diastolic.inMillimetersOfMercury)}")
      }
    }
    if (want("ossigeno") && has(g, OxygenSaturationRecord::class)) {
      val l = read(OxygenSaturationRecord::class, range)
      if (l.isNotEmpty()) line("Ossigeno nel sangue: media ${fmt(l.map { it.percentage.value }.average())}%, minimo ${fmt(l.minOf { it.percentage.value })}%")
    }
    if (want("battito") && has(g, HeartRateVariabilityRmssdRecord::class)) {
      val l = read(HeartRateVariabilityRmssdRecord::class, range)
      if (l.isNotEmpty()) line("Variabilita' cardiaca (HRV): media ${fmt(l.map { it.heartRateVariabilityMillis }.average())} ms")
    }
    if (want("respirazione") && has(g, RespiratoryRateRecord::class)) {
      val l = read(RespiratoryRateRecord::class, range)
      if (l.isNotEmpty()) line("Respirazione: media ${fmt(l.map { it.rate }.average(), 1)} atti/min")
    }
    if (want("temperatura") && has(g, BodyTemperatureRecord::class)) {
      read(BodyTemperatureRecord::class, longRange).maxByOrNull { it.time }?.let {
        line("Temperatura: ${fmt(it.temperature.inCelsius, 1)} C (${df.format(it.time.atZone(zone))})")
      }
    }
    if (want("glicemia") && has(g, BloodGlucoseRecord::class)) {
      read(BloodGlucoseRecord::class, longRange).sortedBy { it.time }.takeLast(5).forEach {
        line("Glicemia ${df.format(it.time.atZone(zone))} ${tf.format(it.time.atZone(zone))}: ${fmt(it.level.inMilligramsPerDeciliter)} mg/dL")
      }
    }
    if (want("vo2max") && has(g, Vo2MaxRecord::class)) {
      read(Vo2MaxRecord::class, TimeRangeFilter.before(end)).maxByOrNull { it.time }?.let {
        line("VO2 max: ${fmt(it.vo2MillilitersPerMinuteKilogram, 1)}")
      }
    }
    val text = out.toString().trim()
    return if (text.lines().size <= 1) "$text\nNessun dato di questo tipo in Health Connect per il periodo." else text
  }

  private fun describe(r: AggregationResult, days: Long, line: (String) -> Unit, fmt: (Double, Int) -> String) {
    r[StepsRecord.COUNT_TOTAL]?.let { line("- Passi: $it" + if (days > 1) " (media ${it / days} al giorno)" else "") }
    r[DistanceRecord.DISTANCE_TOTAL]?.let { line("- Distanza: ${fmt(it.inKilometers, 1)} km") }
    r[FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL]?.let { line("- Piani saliti: ${fmt(it, 0)}") }
    r[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.let { line("- Calorie attive: ${fmt(it.inKilocalories, 0)} kcal") }
    r[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.let { line("- Calorie totali bruciate: ${fmt(it.inKilocalories, 0)} kcal") }
    r[HeartRateRecord.BPM_AVG]?.let { avg ->
      line("- Battito: media $avg bpm, min ${r[HeartRateRecord.BPM_MIN]}, max ${r[HeartRateRecord.BPM_MAX]}")
    }
    r[RestingHeartRateRecord.BPM_AVG]?.let { line("- Battito a riposo: $it bpm") }
    r[SleepSessionRecord.SLEEP_DURATION_TOTAL]?.let {
      line("- Sonno: ${hm(it)}" + if (days > 1) " (media ${hm(it.dividedBy(days))} a notte)" else "")
    }
    r[ExerciseSessionRecord.EXERCISE_DURATION_TOTAL]?.let { line("- Allenamento: ${hm(it)}") }
    r[HydrationRecord.VOLUME_TOTAL]?.let { line("- Acqua: ${fmt(it.inLiters, 1)} litri") }
    r[NutritionRecord.ENERGY_TOTAL]?.let {
      line(
          "- Mangiato: ${fmt(it.inKilocalories, 0)} kcal" +
              (r[NutritionRecord.PROTEIN_TOTAL]?.let { p -> ", proteine ${fmt(p.inGrams, 0)} g" } ?: "") +
              (r[NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL]?.let { c -> ", carboidrati ${fmt(c.inGrams, 0)} g" } ?: "") +
              (r[NutritionRecord.TOTAL_FAT_TOTAL]?.let { f -> ", grassi ${fmt(f.inGrams, 0)} g" } ?: "")
      )
    }
  }

  private suspend fun <T : Record> read(type: KClass<T>, range: TimeRangeFilter): List<T> =
      runCatching { client.readRecords(ReadRecordsRequest(type, range, pageSize = 1000)).records }
          .onFailure { Log.w(TAG, "read ${type.simpleName}", it) }
          .getOrDefault(emptyList())

  private fun hm(d: Duration): String {
    val h = d.toHours()
    val m = d.toMinutes() % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
  }

  private fun exerciseName(type: Int): String =
      when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING -> "corsa"
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "camminata"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> "bici"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "cyclette"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL -> "nuoto in piscina"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "nuoto"
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> "pesi"
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> "sollevamento pesi"
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "escursione"
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "yoga"
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> "HIIT"
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> "ellittica"
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> "vogatore"
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER -> "calcio"
        ExerciseSessionRecord.EXERCISE_TYPE_TENNIS -> "tennis"
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL -> "basket"
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING -> "scale"
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES -> "pilates"
        ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS -> "arti marziali"
        ExerciseSessionRecord.EXERCISE_TYPE_BOXING -> "boxe"
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING -> "ballo"
        else -> "allenamento"
      }

  companion object {
    private const val TAG = "Health"

    val READ_PERMISSIONS: Set<String> =
        listOf(
                StepsRecord::class,
                DistanceRecord::class,
                FloorsClimbedRecord::class,
                ActiveCaloriesBurnedRecord::class,
                TotalCaloriesBurnedRecord::class,
                HeartRateRecord::class,
                RestingHeartRateRecord::class,
                HeartRateVariabilityRmssdRecord::class,
                SleepSessionRecord::class,
                ExerciseSessionRecord::class,
                WeightRecord::class,
                BodyFatRecord::class,
                HeightRecord::class,
                BloodPressureRecord::class,
                OxygenSaturationRecord::class,
                RespiratoryRateRecord::class,
                BodyTemperatureRecord::class,
                BloodGlucoseRecord::class,
                Vo2MaxRecord::class,
                HydrationRecord::class,
                NutritionRecord::class,
            )
            .map { HealthPermission.getReadPermission(it) }
            .toSet()

    /** Tutto quello da chiedere: lettura, storico oltre 30 giorni, lettura con lo schermo spento. */
    val ALL_PERMISSIONS: Set<String> =
        READ_PERMISSIONS +
            HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY +
            HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    val TYPES =
        listOf(
            "riepilogo", "passi", "attivita", "calorie", "battito", "sonno", "allenamenti", "peso",
            "pressione", "ossigeno", "respirazione", "temperatura", "glicemia", "vo2max", "acqua", "alimentazione",
        )
  }
}
