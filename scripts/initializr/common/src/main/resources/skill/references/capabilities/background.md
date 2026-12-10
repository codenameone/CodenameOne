# com.codename1.background

Public API in `com.codename1.background` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

BackgroundFetch | background fetch, WorkManager, BGTaskScheduler, periodic background task, JobScheduler | com.codename1.background.BackgroundFetch | An interface that can be implemented by an app's main class to support background fetch. | 
BackgroundTask | background task, run in background, finish task when backgrounded | com.codename1.background.BackgroundTask | Schedules a one-shot deferrable processing task that the operating system runs at a convenient time after an earliest-begin date. | 
BackgroundWork |  | com.codename1.background.BackgroundWork | Entry point for scheduling constraint-aware background work. | 
BackgroundWorker |  | com.codename1.background.BackgroundWorker | Implemented by an application class to perform constraint-aware background work scheduled through BackgroundWork#schedule(WorkRequest). | 
com.codename1.background |  | com.codename1.background | Background fetch is a mechanism whereby an application is granted permission by the operating system to update its data periodically. | 
ForegroundService | foreground service, long running service | com.codename1.background.ForegroundService | Runs a long lived task while a persistent system notification is shown to the user. | 
WorkRequest |  | com.codename1.background.WorkRequest | Describes a unit of constraint-aware background work to be scheduled with BackgroundWork#schedule(WorkRequest). | 
