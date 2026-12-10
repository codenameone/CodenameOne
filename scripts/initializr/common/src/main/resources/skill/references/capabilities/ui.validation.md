# com.codename1.ui.validation

Public API in `com.codename1.ui.validation` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.ui.validation |  | com.codename1.ui.validation | The validation framework allows us to mark invalid input in text components and disable components in the case of invalid input | 
Constraint |  | com.codename1.ui.validation.Constraint | To perform validation we add a constraint to a validator, a constraint defines whether a value if valid for a given object | 
ExistInConstraint |  | com.codename1.ui.validation.ExistInConstraint | Creates a validation constraint to ensure input value exists in a list of items | 
GroupConstraint |  | com.codename1.ui.validation.GroupConstraint | Groups several constraints as if they are one constraint | 
LengthConstraint |  | com.codename1.ui.validation.LengthConstraint | Creates a validation constraint based on minimum input length | 
NotConstraint |  | com.codename1.ui.validation.NotConstraint | Negates a group of constraints, such that, if any of its child constraints is true, it returns false. | 
NumericConstraint |  | com.codename1.ui.validation.NumericConstraint | Forces the value to be a number potentially within specific bounds | 
RegexConstraint |  | com.codename1.ui.validation.RegexConstraint | Creates a validation constraint based on a regular expression | 
Validator | form validation, input validation, validators, required field, email validation | com.codename1.ui.validation.Validator | Binds validation constraints to form elements, when validation fails it can be highlighted directly on the component via an emblem or change of the UIID (to original UIID name + "Invalid" e.g. | references/binding-and-validation.md
