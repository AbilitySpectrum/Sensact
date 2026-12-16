/* * * * * * * * * * * * * * * * * * * * * * * * * * * * 
    This file is part of the Sensact Arduino software.

    Sensact Arduino software is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Sensact Arduino software is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this Sensact Arduino software.  
    If not, see <https://www.gnu.org/licenses/>.   
 * * * * * * * * * * * * * * * * * * * * * * * * * * * */ 

#include "Sensact.h"
#include "Sensors.h"
#include "Triggers.h"
#include "Actions.h"
#include "IO.h"
#include <EEPROM.h>
#include <SoftwareSerial.h>
//#include <IRLib2.h>
#include <Wire.h>

#ifdef MEMCHECK
#define MEMCHECK_SIZE 652
brkPoints BreakPoints;
char memcheck_done = 0;
char memcheck_started = 0;
#endif

enum rMode{RUN, REPORT, IDLEX};  // IDLE seems to be a keyword - thus IDLEX.
rMode runMode;

extern Sensors sensors;
extern PCInputSensor *pcInput;  // Needed here so we can push commands to it.
Triggers triggers;
extern Actors actors;
SerialInputStream serialInput;
SerialOutputStream serialOutput;

long lastActionTime = 0;

// Phone accessibility button
const int PHONE_BUTTON_SENSOR_ID = 1;

const int PHONE_BUTTON_PRESS_THRESHOLD = 700;
const int PHONE_BUTTON_RELEASE_THRESHOLD = 300;

// Hold for 3 seconds = reject
const unsigned long PHONE_LONG_PRESS_MS = 3000;

// Dedicated commands to C5
const uint8_t PHONE_CMD_SHORT = 0xA1;
const uint8_t PHONE_CMD_LONG  = 0xA2;

bool phoneButtonWasPressed = false;
bool phoneLongPressSent = false;
unsigned long phoneButtonPressedAt = 0;

void setup() {
  pinMode(LED_RED, OUTPUT);
  pinMode(LED_GREEN, OUTPUT);
  pinMode(LED_BLUE, OUTPUT);
  
  
  Serial.begin(9600);
  Serial1.begin(9600);

#ifdef MEMCHECK
  BreakPoints.atStart = (int) __brkval;
#endif
  sensors.init();
  actors.init();
  triggers.init(sensors.getHighestID());
#ifdef MEMCHECK
  BreakPoints.triggersInit = (int) __brkval;
#endif

  runMode = RUN;
  setLED();

}

void loop() {
  int cmd = checkForCommand();
  int val;
  
//  Serial.print(F("ram: ")); Serial.println(freeRam());
//  delay(1000);

#ifdef MEMCHECK
  if (runMode == IDLEX) {
    if (!memcheck_started) {
      startMemCheck();
      memcheck_started = 1;
    }
    if (!memcheck_done) {
      doMemCheck();
      memcheck_done = 1;
    }
//    Serial.print(F("ram: ")); Serial.println(freeRam());
  } else {
    memcheck_done = 0;
  }
#endif

  switch(cmd) {
    case START_OF_TRIGGER_BLOCK:
      serialInput.init();
      val = triggers.readTriggers(&serialInput);
      if (val == IO_ERROR) {
        flashLED(LED_RED);
        tone(SENSACT_BUZZER, 190, 500);
      } else {
        flashLED(LED_GREEN);
        tone(SENSACT_BUZZER, 800, 200);
        delay(500);
        tone(SENSACT_BUZZER, 800, 200);
        triggers.reset();
        actors.reset();
        sensors.reset();
      }
      break;
      
    case REQUEST_TRIGGERS:
      serialOutput.init();
      triggers.sendTriggers(&serialOutput);
      break;
      
    case GET_VERSION: // Get Version also sets IDLEX mode.
      sendVersionInfo();  
      runMode = IDLEX;
      setLED();
      break;
      
    case RUN_SENSACT:
      runMode = RUN;
      triggers.reset();
      actors.reset();
      sensors.reset();

      phoneButtonWasPressed = false;
      phoneLongPressSent = false;
      phoneButtonPressedAt = 0;

      setLED();
      break;
      
    case REPORT_MODE:
      runMode = REPORT;
      setLED();
      break;
    
    case KEYBOARD_CMD: {
      int keyboardCmd = Serial.read();
      pcInput->setNextCmd(keyboardCmd);
      break;
    }

  }
  
  const SensorData *pSensorData;
  
  if (runMode == REPORT) {
    if ((lastActionTime + REPORTING_INTERVAL) < millis()) {
      pSensorData = sensors.getData();
      report(pSensorData);
      lastActionTime = millis();
    }
    
  } else if (runMode == RUN) {

  if ((lastActionTime + READING_INTERVAL) < millis()) {

    pSensorData = sensors.getData();


    // ================================================
    // PHONE BUTTON - SENSOR 5
    // ================================================

    int phoneButtonValue = 0;
    bool phoneButtonFound = false;


    for (int i = 0; i < pSensorData->length(); i++) {

      const SensorDatum *d =
        pSensorData->getValue(i);


      if (d->sensorID == PHONE_BUTTON_SENSOR_ID) {

        phoneButtonValue =
          d->sensorValue;

        phoneButtonFound =
          true;

        break;
      }
    }


    if (phoneButtonFound) {

      // ----------------------------------------------
      // BUTTON PRESSED
      // ----------------------------------------------

      if (
        !phoneButtonWasPressed &&
        phoneButtonValue > PHONE_BUTTON_PRESS_THRESHOLD
      ) {

        phoneButtonWasPressed = true;
        phoneLongPressSent = false;
        phoneButtonPressedAt = millis();
      }


      // ----------------------------------------------
      // LONG PRESS - 3 SECONDS
      // ----------------------------------------------

      if (
        phoneButtonWasPressed &&
        !phoneLongPressSent &&
        phoneButtonValue > PHONE_BUTTON_RELEASE_THRESHOLD
      ) {

        unsigned long heldMs =
          millis() - phoneButtonPressedAt;


        if (heldMs >= PHONE_LONG_PRESS_MS) {

          // 0xA2 = LONG
          Serial1.write(PHONE_CMD_LONG);

          phoneLongPressSent = true;
        }
      }


      // ----------------------------------------------
      // BUTTON RELEASED
      // ----------------------------------------------

      if (
        phoneButtonWasPressed &&
        phoneButtonValue < PHONE_BUTTON_RELEASE_THRESHOLD
      ) {

        // If it was released before 3 seconds:
        // 0xA1 = SHORT
        if (!phoneLongPressSent) {

          Serial1.write(PHONE_CMD_SHORT);
        }


        // Reset for next press
        phoneButtonWasPressed = false;
        phoneLongPressSent = false;
        phoneButtonPressedAt = 0;
      }
    }


    // ================================================
    // ORIGINAL SENSACT FUNCTIONALITY
    // ================================================

    const ActionData *pActionData =
      triggers.getActions(pSensorData);

    actors.doActions(pActionData);

    lastActionTime = millis();
  }

}
}

int checkForCommand() {
  while(Serial.available()) {
    int val = Serial.read();
    // Is it one of the unique command characters (Q,R,S,T,U or V) ?
    if (val >= MIN_COMMAND && val <= MAX_COMMAND) {
      return val;
    }
  }
  return 0;
}

void flashLED(int led) {
  ledsOff();
  delay(250);
  digitalWrite(led, HIGH);
  delay(250);
  digitalWrite(led, LOW);
  delay(250);
  setLED();
}

void setLED() {
  ledsOff();
  if (runMode == RUN) {
     digitalWrite(LED_GREEN, HIGH);
  } else if (runMode == REPORT) {  
     digitalWrite(LED_RED, HIGH);
  } else { // IDLEX mode
     digitalWrite(LED_BLUE, HIGH);
  }
} 
  
void ledsOff() {
  digitalWrite(LED_RED, LOW);
  digitalWrite(LED_BLUE, LOW);
  digitalWrite(LED_GREEN, LOW);
}  

void sendVersionInfo() {
  Serial.print(GET_VERSION);  // V
  Serial.print(VERSION);  // version #
  Serial.print(END_OF_BLOCK); // Z
}

// Report sensor values
void report(const SensorData *sdata) {
  serialOutput.init();
  serialOutput.putChar(START_OF_SENSOR_DATA);
  int len = sdata->length();
  serialOutput.putNum(len);
  for(int i=0; i<len; i++) {
    const SensorDatum *d = sdata->getValue(i);
    serialOutput.putID(d->sensorID);
    serialOutput.putNum(d->sensorValue);
  }
  serialOutput.putChar('\n');  // For debug readability
  serialOutput.putChar(END_OF_BLOCK);
}

int freeRam ()  {
   extern int __heap_start, *__brkval; 
   int v; 
   return (int) &v - (__brkval == 0 ? (int) &__heap_start : (int) __brkval); 
}

#ifdef MEMCHECK
char *memBuf;
void startMemCheck() {
  memBuf = new char[MEMCHECK_SIZE];
  for(int i=0; i<MEMCHECK_SIZE; i++) {
    memBuf[i] = 1;
  }
}

void doMemCheck() {
  extern int __heap_start; 
  int i;
  for(i=0; i<MEMCHECK_SIZE; i++) {
    if (memBuf[i] != 1) {
      break;
    }
  }
  Serial.println();
  Serial.println((int) &__heap_start);
  Serial.println(BreakPoints.atStart);
  Serial.println(BreakPoints.sensorsAlloc);
  Serial.println(BreakPoints.sensorsInit);
  Serial.println(BreakPoints.actorsAlloc);
  Serial.println(BreakPoints.actorsInit);
  Serial.println(BreakPoints.triggersInit);
  Serial.println((int) __brkval);

  Serial.println((int) &i);

  Serial.println((int)memBuf);
  Serial.print("MemCheck: "); Serial.println(i);
}
#endif
  
