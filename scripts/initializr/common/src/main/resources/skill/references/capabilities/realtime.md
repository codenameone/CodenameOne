# com.codename1.realtime

Public API in `com.codename1.realtime` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AllocationAllowed |  | com.codename1.realtime.AllocationAllowed | Marks a method that a RealtimeTask's cycle() may call although it allocates. | 
com.codename1.realtime |  | com.codename1.realtime | Real-time threads: periodic work released on time, at a fixed operating-system priority, that the garbage collector does not stop. | 
Realtime |  | com.codename1.realtime.Realtime | Entry point to real-time threads: periodic tasks that run at a fixed operating-system priority, are released on an absolute clock, and are not paused by the garbage collector. | 
RealtimeAllocationError |  | com.codename1.realtime.RealtimeAllocationError | Thrown out of a RealtimeTask's cycle() when the cycle allocates beyond its budget (RealtimeParameters#setAllocationBudget(int), zero unless set). | 
RealtimeParameters |  | com.codename1.realtime.RealtimeParameters | How a RealtimeThread is scheduled: its period, its operating-system priority, the CPU it runs on and how much it may allocate per period. | 
RealtimeStatistics |  | com.codename1.realtime.RealtimeStatistics | A snapshot of how a RealtimeThread's periods went: how late each release woke the thread (latency), how long its cycles ran, and how many releases it missed. | 
RealtimeTask |  | com.codename1.realtime.RealtimeTask | The work a RealtimeThread runs every period. | 
RealtimeThread |  | com.codename1.realtime.RealtimeThread | A thread that runs a RealtimeTask once per period. | 
