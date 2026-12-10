# com.codename1.sensors

Public API in `com.codename1.sensors` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.sensors |  | com.codename1.sensors | Cross platform access to the device motion sensors and high level gesture detection. | 
GestureEvent |  | com.codename1.sensors.GestureEvent | A high level gesture detected by the framework from the motion sensor stream and delivered to a GestureListener. | 
GestureListener |  | com.codename1.sensors.GestureListener | Receives high level gestures (shake, flip, tilt, pick up, free fall) derived from the motion sensors. | 
MotionEvent |  | com.codename1.sensors.MotionEvent | A single immutable reading from a motion sensor delivered to a MotionSensorListener. | 
MotionSensor |  | com.codename1.sensors.MotionSensor | Represents a single motion sensor (for example the accelerometer or the gyroscope). | 
MotionSensorListener |  | com.codename1.sensors.MotionSensorListener | Receives raw readings from a MotionSensor. | 
MotionSensorManager | accelerometer, gyroscope, magnetometer, compass, SensorManager, CoreMotion, device motion, shake detection | com.codename1.sensors.MotionSensorManager | Cross platform access to the device motion sensors (accelerometer, gyroscope, magnetometer and the derived gravity, linear acceleration and orientation) together with high level gesture detection (shake, flip, tilt, p... | 
