# com.codename1.health

Public API in `com.codename1.health` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AggregateMetric |  | com.codename1.health.AggregateMetric | What to compute over an aggregation bucket. | 
AggregateQuery |  | com.codename1.health.AggregateQuery | Describes a bucketed summary read against HealthStore. | 
AggregateResult |  | com.codename1.health.AggregateResult | One bucket of an AggregateQuery result: a span of time and the metrics computed over it. | 
BloodPressureMeasurement |  | com.codename1.health.sensors.BloodPressureMeasurement | A decoded Blood Pressure Measurement, characteristic 0x2A35, or the Intermediate Cuff Pressure, 0x2A36, which shares the same layout. | 
BloodPressureSample |  | com.codename1.health.BloodPressureSample | A blood-pressure reading: systolic and diastolic together, plus an optional pulse. | 
BodySensorLocation |  | com.codename1.health.sensors.BodySensorLocation | The values of the Body Sensor Location characteristic, 0x2A38, as reported by SensorSession#getBodySensorLocation(). | 
CategorySample |  | com.codename1.health.CategorySample | An enumerated observation with no natural unit -- menstrual flow, for example. | 
com.codename1.health |  | com.codename1.health | Cross-platform health data: reading and writing samples, aggregating them over time, watching the store for changes, and recording workouts. | 
com.codename1.health.nutrition |  | com.codename1.health.nutrition | Logged food and drink, as a sparse set of nutrient amounts. | 
com.codename1.health.sensors |  | com.codename1.health.sensors | Standard Bluetooth SIG health sensors -- heart-rate straps, power meters, speed and cadence sensors, foot pods, thermometers, scales, blood-pressure cuffs and glucose meters. | 
com.codename1.health.workout |  | com.codename1.health.workout | Workout recording, live where the operating system supports it and framework-recorded everywhere else. | 
CscMeasurement |  | com.codename1.health.sensors.CscMeasurement | A decoded Cycling Speed and Cadence Measurement, characteristic 0x2A5B. | 
CyclingPowerMeasurement |  | com.codename1.health.sensors.CyclingPowerMeasurement | A decoded Cycling Power Measurement, characteristic 0x2A63. | 
GlucoseMeasurement |  | com.codename1.health.sensors.GlucoseMeasurement | A decoded Glucose Measurement, characteristic 0x2A18. | 
GlucoseRecordFilter |  | com.codename1.health.sensors.GlucoseRecordFilter | Selects which stored records a glucose meter should replay, for SensorSession#requestStoredRecords(GlucoseRecordFilter). | 
Health | HealthKit, Health Connect, Google Fit, steps, heart rate, workouts data | com.codename1.health.Health | Entry point for the Codename One health API -- reading and writing health data, watching it for changes, recording workouts, and streaming from Bluetooth health sensors. | 
HealthAccess |  | com.codename1.health.HealthAccess | One data type paired with one direction of access. | 
HealthAggregationStyle |  | com.codename1.health.HealthAggregationStyle | How a HealthDataType combines over a time bucket. | 
HealthAnchor |  | com.codename1.health.HealthAnchor | An opaque cursor marking how far through a data type's change history the app has read. | 
HealthAuthorizationStatus |  | com.codename1.health.HealthAuthorizationStatus | The app's authorization for one data type and one direction. | 
HealthAvailability |  | com.codename1.health.HealthAvailability | Whether a platform health store is usable right now, and if not, why. | 
HealthBackgroundListener |  | com.codename1.health.HealthBackgroundListener | Receives health-store changes even after the app's process has been killed and relaunched. | 
HealthBackgroundListenerFactory |  | com.codename1.health.HealthBackgroundListenerFactory | Creates HealthBackgroundListener instances after the app's process has been killed and relaunched. | 
HealthChangeBatch |  | com.codename1.health.HealthChangeBatch | A set of changes since the last time a subscription was drained. | 
HealthChangeListener |  | com.codename1.health.HealthChangeListener | Receives health-store changes while the app is running. | 
HealthConfigurationException |  | com.codename1.health.HealthConfigurationException | Thrown when the app is missing build configuration that the health APIs cannot work without -- an absent ios.NSHealthShareUsageDescription build hint, a missing Health Connect privacy-policy declaration. | 
HealthDataKind |  | com.codename1.health.HealthDataKind | What shape of data a HealthDataType produces, and therefore which HealthSample subclass a query for it returns. | 
HealthDataType |  | com.codename1.health.HealthDataType | A kind of health data -- steps, heart rate, sleep, body mass. | 
HealthDeleteRequest |  | com.codename1.health.HealthDeleteRequest | Describes what to delete from HealthStore, either by identifier or by type and time range. | 
HealthError |  | com.codename1.health.HealthError | Typed failure reasons carried by HealthException. | 
HealthException |  | com.codename1.health.HealthException | The failure delivered through an AsyncResource when a health operation does not succeed. | 
HealthInterval |  | com.codename1.health.HealthInterval | The bucket width of an AggregateQuery -- "per hour", "per calendar day", "per calendar month". | 
HealthQuantity |  | com.codename1.health.HealthQuantity | An immutable value paired with the HealthUnit it is expressed in. | 
HealthRequestStatus |  | com.codename1.health.HealthRequestStatus | Whether presenting the authorization sheet would actually show the user anything. | 
HealthSample |  | com.codename1.health.HealthSample | The base of every health record: what it measures and when. | 
HealthSensor |  | com.codename1.health.sensors.HealthSensor | A discovered health sensor: what it is, what it advertises, and how strong its signal was. | 
HealthSensorProfile |  | com.codename1.health.sensors.HealthSensorProfile | A standard Bluetooth SIG health sensor profile -- the service a device advertises and the measurements it produces. | 
HealthSensors |  | com.codename1.health.sensors.HealthSensors | Discovers and streams from standard Bluetooth SIG health sensors -- heart-rate straps, power meters, speed and cadence sensors, foot pods, thermometers, scales, blood-pressure cuffs and glucose meters. | 
HealthSource |  | com.codename1.health.HealthSource | Where a sample came from -- which app wrote it and, when known, which device produced it. | 
HealthStore |  | com.codename1.health.HealthStore | Reads, writes and watches the platform health store -- HealthKit on iOS, Health Connect on Android, a local store elsewhere. | 
HealthSubscription |  | com.codename1.health.HealthSubscription | A live handle on a registered subscription. | 
HealthTimeRange |  | com.codename1.health.HealthTimeRange | A half-open span of time, [start, end), in epoch milliseconds UTC. | 
HealthUnit |  | com.codename1.health.HealthUnit | A unit of measure for health data. | 
HealthUnitDimension |  | com.codename1.health.HealthUnitDimension | The physical dimension of a HealthUnit. | 
HealthWriteResult |  | com.codename1.health.HealthWriteResult | The outcome of a write. | 
HeartRateMeasurement |  | com.codename1.health.sensors.HeartRateMeasurement | A decoded Heart Rate Measurement, characteristic 0x2A37. | 
Nutrient |  | com.codename1.health.nutrition.Nutrient | A single nutrient that a NutritionSample can carry -- a macronutrient, a vitamin, a mineral. | 
NutritionSample |  | com.codename1.health.nutrition.NutritionSample | A logged food or meal, carrying whichever nutrients are known about it. | 
QuantitySample |  | com.codename1.health.QuantitySample | A numeric measurement with a unit -- the most common kind of health sample. | 
RecordingMethod |  | com.codename1.health.RecordingMethod | How a sample came to exist. | 
RscMeasurement |  | com.codename1.health.sensors.RscMeasurement | A decoded Running Speed and Cadence Measurement, characteristic 0x2A53. | 
SamplePage |  | com.codename1.health.SamplePage | One page of samples, plus the token needed to fetch the next. | 
SampleQuery |  | com.codename1.health.SampleQuery | Describes a read against HealthStore. | 
SensorDiscoveryListener |  | com.codename1.health.sensors.SensorDiscoveryListener | Receives sensors found during a scan. | 
SensorSampleListener |  | com.codename1.health.sensors.SensorSampleListener | Receives measurements and state changes from a SensorSession. | 
SensorScan |  | com.codename1.health.sensors.SensorScan | A running sensor scan. | 
SensorScanSettings |  | com.codename1.health.sensors.SensorScanSettings | Which sensors to look for and for how long. | 
SensorSession |  | com.codename1.health.sensors.SensorSession | A live connection to one health sensor, decoding its notifications into health samples. | 
SensorSessionOptions |  | com.codename1.health.sensors.SensorSessionOptions | How a SensorSession should behave: reconnection, where samples go, and how stale a cached reading may be. | 
SensorSessionState |  | com.codename1.health.sensors.SensorSessionState | The lifecycle of a SensorSession. | 
SeriesSample |  | com.codename1.health.SeriesSample | A run of measurements that share one record identity -- a beat-to-beat heart-rate trace, a cadence series. | 
SessionSample |  | com.codename1.health.SessionSample | A bounded activity that groups child data -- a workout, a night's sleep, a logged meal. | 
SleepSample |  | com.codename1.health.SleepSample | A sleep session, optionally broken into SleepStageInterval spans. | 
SleepStage |  | com.codename1.health.SleepStage | One stage within a SleepSample. | 
SleepStageInterval |  | com.codename1.health.SleepStageInterval | A contiguous span of one SleepStage inside a SleepSample. | 
SleepStageSupport |  | com.codename1.health.SleepStageSupport | How much stage detail a SleepSample actually carries. | 
SubscriptionRequest |  | com.codename1.health.SubscriptionRequest | Describes a standing subscription to changes in the health store. | 
TemperatureMeasurement |  | com.codename1.health.sensors.TemperatureMeasurement | A decoded Temperature Measurement, characteristic 0x2A1C. | 
WeightMeasurement |  | com.codename1.health.sensors.WeightMeasurement | A decoded Weight Measurement, characteristic 0x2A9D. | 
WorkoutActivityType |  | com.codename1.health.WorkoutActivityType | What kind of exercise a workout records. | 
WorkoutConfiguration |  | com.codename1.health.workout.WorkoutConfiguration | Describes a workout about to be started. | 
WorkoutEvent |  | com.codename1.health.workout.WorkoutEvent | A marked moment inside a workout -- a lap, a segment boundary, a user-placed marker. | 
WorkoutLocationType |  | com.codename1.health.workout.WorkoutLocationType | Whether a workout happens indoors or outdoors. | 
WorkoutManager |  | com.codename1.health.workout.WorkoutManager | Starts and tracks workout recordings. | 
WorkoutSample |  | com.codename1.health.WorkoutSample | A completed workout: what kind, how long, and the totals the platform computed for it. | 
WorkoutSession |  | com.codename1.health.workout.WorkoutSession | A workout being recorded. | 
WorkoutSessionListener |  | com.codename1.health.workout.WorkoutSessionListener | Receives workout lifecycle and statistics updates. | 
WorkoutSessionState |  | com.codename1.health.workout.WorkoutSessionState | The lifecycle of a WorkoutSession. | 
