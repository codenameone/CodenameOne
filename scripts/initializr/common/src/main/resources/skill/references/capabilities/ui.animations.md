# com.codename1.ui.animations

Public API in `com.codename1.ui.animations` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Animation |  | com.codename1.ui.animations.Animation | Allows any object to react to events and draw an animation at a fixed interval. | 
AnimationObject |  | com.codename1.ui.animations.AnimationObject | An animation object is an element within the timeline that has a visibility state for rendering at a given point in time. | 
AnimationTime |  | com.codename1.ui.animations.AnimationTime | Pluggable time source for animations across the framework. | 
BubbleTransition |  | com.codename1.ui.animations.BubbleTransition | A Transitions that animates the destination component as a growing window until the destination is displayed in place. | 
com.codename1.ui.animations |  | com.codename1.ui.animations | All components are animatable by potential and additional animations (unrelated to a specific component) can be installed on the fly, transitions between forms are also handled as part of this package. | 
CommonTransitions | screen transition, slide transition, fade transition, page animation, activity animation, segue | com.codename1.ui.animations.CommonTransitions | Contains common transition animations that can be applied to forms & components including the following types: | 
ComponentAnimation |  | com.codename1.ui.animations.ComponentAnimation | Parent class representing an animation object within the AnimationManager queue. | 
ContainerTransformTransition |  | com.codename1.ui.animations.ContainerTransformTransition | A transition in which one component GROWS into the whole of the next form, the way Material's container transform does: a card or a button becomes the page it opens. | 
CupertinoPageTransition |  | com.codename1.ui.animations.CupertinoPageTransition | The iOS page push: two pages moving at different speeds, over different distances. | 
FlipTransition |  | com.codename1.ui.animations.FlipTransition | A Transitions that flips between 2 components/forms using perspective transform where available. | 
MorphTransition |  | com.codename1.ui.animations.MorphTransition | A transition inspired by the Android L release morph activity effect allowing a set of components in one form/container to morph into another in a different container/form. | 
Motion | animation curve, easing, interpolator, tween, spring animation | com.codename1.ui.animations.Motion | Abstracts the notion of physical motion over time from a numeric location to another. | 
Timeline | animated image, frame animation, timeline | com.codename1.ui.animations.Timeline | A timeline represents the motions of animation objects | 
Transition |  | com.codename1.ui.animations.Transition | Represents a transition animation between two forms this class is used internally by Display to play an animation when moving from one form to the next. | 
