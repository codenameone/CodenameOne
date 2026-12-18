# com.codename1.settings

Public API in `com.codename1.settings` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

ActionSetting |  | com.codename1.settings.ActionSetting | A button in the settings screen that runs an action -- "Clear cache", "Send logs", "Crash now". | 
BooleanSetting |  | com.codename1.settings.BooleanSetting | An on/off setting, shown as a switch. | 
ChoiceSetting |  | com.codename1.settings.ChoiceSetting | One value out of a fixed list, shown as a picker. | 
com.codename1.settings |  | com.codename1.settings | Application settings that persist themselves and build their own screen. | 
DebugUnlock |  | com.codename1.settings.DebugUnlock | Decides how a user reveals the settings marked Setting#VISIBILITY_DEBUG. | 
DoubleSetting |  | com.codename1.settings.DoubleSetting | A decimal number within a range, shown as a numeric text field. | 
IntSetting |  | com.codename1.settings.IntSetting | A whole number within a range, shown as a picker of the values in the range. | 
Setting |  | com.codename1.settings.Setting | One entry of the application's settings: a value persisted in com.codename1.io.Preferences under #getKey(), together with what the generated settings screen needs to show it -- a title, an optional description, a grou... | 
SettingListener |  | com.codename1.settings.SettingListener | Hears about changes to a Setting's value. | 
Settings |  | com.codename1.settings.Settings | The application's settings: one registry of Setting objects, a generated settings screen for them and a command that opens it from the right place on every platform. | 
SettingsForm |  | com.codename1.settings.SettingsForm | The settings screen Settings#show() opens: a SettingsPanel in a form of its own, with a back command and a search field. | 
SettingsPanel |  | com.codename1.settings.SettingsPanel | The settings themselves, as a component: what SettingsForm shows, and what an application embeds in a dialog, a sheet or a window of its own. | 
TextSetting |  | com.codename1.settings.TextSetting | A free text setting, shown as a text field. | 
