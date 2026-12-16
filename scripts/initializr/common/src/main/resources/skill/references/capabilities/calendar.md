# com.codename1.calendar

Public API in `com.codename1.calendar` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

CalDavAuthentication |  | com.codename1.calendar.CalDavAuthentication | App-owned CalDAV authentication strategy. | 
CalDavCalendarSource |  | com.codename1.calendar.CalDavCalendarSource | Standards-based CalDAV source. | 
CalendarAccess |  | com.codename1.calendar.CalendarAccess | Permission level requested from a local or online calendar source. | 
CalendarAlarm |  | com.codename1.calendar.CalendarAlarm | An event/task alarm, either absolute or relative to its start/due time. | 
CalendarAttachment |  | com.codename1.calendar.CalendarAttachment | Attachment metadata and optional content for providers that support upload. | 
CalendarAttendee |  | com.codename1.calendar.CalendarAttendee | A person, group, or resource invited to an event. | 
CalendarAuthorizationStatus |  | com.codename1.calendar.CalendarAuthorizationStatus | Current authorization status for an access level. | 
CalendarAuthToken |  | com.codename1.calendar.CalendarAuthToken | App-owned OAuth bearer token returned to an online source. | 
CalendarCache |  | com.codename1.calendar.CalendarCache | Persistence seam used by CalendarSyncEngine. | 
CalendarCapabilities |  | com.codename1.calendar.CalendarCapabilities | Immutable set of capabilities advertised by a source or calendar. | 
CalendarCapability |  | com.codename1.calendar.CalendarCapability | A granular operation that a calendar source or collection may support. | 
CalendarChange |  | com.codename1.calendar.CalendarChange | Describes a local notification or delta-sync change. | 
CalendarChangeListener |  | com.codename1.calendar.CalendarChangeListener | Listener for source changes. | 
CalendarConference |  | com.codename1.calendar.CalendarConference | Online meeting metadata associated with an event. | 
CalendarConflict |  | com.codename1.calendar.CalendarConflict | A queued local mutation that conflicts with the provider version. | 
CalendarDateTime |  | com.codename1.calendar.CalendarDateTime | Either a zoned date-time or an all-day date. | 
CalendarError |  | com.codename1.calendar.CalendarError | Portable failure categories for calendar operations. | 
CalendarEvent |  | com.codename1.calendar.CalendarEvent | A portable calendar event. | 
CalendarException |  | com.codename1.calendar.CalendarException | Exception returned by asynchronous calendar operations. | 
CalendarHttpRequest |  | com.codename1.calendar.CalendarHttpRequest | Provider HTTP request. | 
CalendarHttpResponse |  | com.codename1.calendar.CalendarHttpResponse | Provider HTTP response body and selected concurrency/authentication headers. | 
CalendarHttpTransport |  | com.codename1.calendar.CalendarHttpTransport | (interface) | 
CalendarInfo |  | com.codename1.calendar.CalendarInfo | A calendar or task-list collection exposed by a source. | 
CalendarManager | device calendar, EventKit, CalendarContract, add calendar event, CalDAV | com.codename1.calendar.CalendarManager | Registry and entry point for device and online calendar sources. | 
CalendarModelCodec |  | com.codename1.calendar.CalendarModelCodec | Lossless map encoding used by the offline cache and provider fixtures. | 
CalendarMutationScope |  | com.codename1.calendar.CalendarMutationScope | Scope when modifying or deleting a recurring item. | 
CalendarPage |  | com.codename1.calendar.CalendarPage | One provider page, including continuation and incremental-sync tokens. | 
CalendarQuery |  | com.codename1.calendar.CalendarQuery | Query options shared by event and task listing operations. | 
CalendarRecurrenceRule |  | com.codename1.calendar.CalendarRecurrenceRule | Portable RFC-5545-style recurrence rule. | 
CalendarSource |  | com.codename1.calendar.CalendarSource | Base contract shared by local stores and online providers. | 
CalendarSyncEngine |  | com.codename1.calendar.CalendarSyncEngine | Opt-in local-first mutation queue. | 
CalendarSyncResult |  | com.codename1.calendar.CalendarSyncResult | Outcome of a manual/background synchronization pass. | 
CalendarTask |  | com.codename1.calendar.CalendarTask | A task/reminder in a task collection. | 
CalendarTokenProvider |  | com.codename1.calendar.CalendarTokenProvider | Supplies app-owned OAuth tokens. | 
com.codename1.calendar |  | com.codename1.calendar | Cross-platform access to local device calendars and explicitly registered online calendar sources. | 
DefaultCalendarHttpTransport |  | com.codename1.calendar.DefaultCalendarHttpTransport | Default asynchronous transport backed by Codename One networking. | 
FreeBusyInterval |  | com.codename1.calendar.FreeBusyInterval | Busy interval returned by a scheduling/free-busy query. | 
GoogleCalendarSource |  | com.codename1.calendar.GoogleCalendarSource | Google Calendar and Google Tasks implementation. | 
ICalendarCodec |  | com.codename1.calendar.ICalendarCodec | Reads and writes the interoperable portion of RFC 5545 used by events, tasks, CalDAV, and file import/export. | 
LocalCalendarSource |  | com.codename1.calendar.LocalCalendarSource | Device calendar source. | 
MemoryCalendarCache |  | com.codename1.calendar.MemoryCalendarCache | Process-local cache, useful for tests or sessions that must leave no data on disk. | 
MicrosoftCalendarSource |  | com.codename1.calendar.MicrosoftCalendarSource | Microsoft Graph calendar and Microsoft To Do source. | 
OAuthCalendarSource |  | com.codename1.calendar.OAuthCalendarSource | Shared authenticated HTTP behavior for online calendar sources. | 
OidcCalendarTokenProvider |  | com.codename1.calendar.OidcCalendarTokenProvider | In-memory adapter around an application-configured OidcClient. | 
StorageCalendarCache |  | com.codename1.calendar.StorageCalendarCache | Opt-in persistent cache backed by application Storage. | 
