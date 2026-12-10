# com.codename1.ui.layouts

Public API in `com.codename1.ui.layouts` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AC |  | com.codename1.ui.layouts.mig.AC | A constraint that holds the column or row constraints for the grid. | 
BorderLayout | border layout, center layout, center a component, ConstraintLayout (simple), dock layout | com.codename1.ui.layouts.BorderLayout | A border layout lays out a container, arranging and resizing its components to fit in five regions: north, south, east, west, and center. | references/ui-components.md
BoundSize |  | com.codename1.ui.layouts.mig.BoundSize | A size that contains minimum, preferred and maximum size of type UnitValue. | 
BoxLayout | vertical layout, horizontal layout, LinearLayout, VStack, HStack, Column, Row, flex column, flex row | com.codename1.ui.layouts.BoxLayout | Layout manager that places elements in a row (X_AXIS) or column (Y_AXIS) according to box orientation. | references/ui-components.md
CC |  | com.codename1.ui.layouts.mig.CC | A simple value holder for one component's constraint. | 
com.codename1.ui.layouts |  | com.codename1.ui.layouts | Layout managers allow a com.codename1.ui.Container to arrange its components by a set of rules that adapt to specific densities (ppi - pixels per inch). | 
com.codename1.ui.layouts.mig |  | com.codename1.ui.layouts.mig | Codename One port of the MiG Layout manager. | 
ComponentWrapper |  | com.codename1.ui.layouts.mig.ComponentWrapper | A class that wraps the important parts of a Component. | 
ConstraintParser |  | com.codename1.ui.layouts.mig.ConstraintParser | Parses string constraints. | 
ContainerWrapper |  | com.codename1.ui.layouts.mig.ContainerWrapper | A class that wraps a container that contains components. | 
CoordinateLayout |  | com.codename1.ui.layouts.CoordinateLayout | Allows laying out components based on absolute positions/sizes that are adapted based on available space for the layout. | 
DimConstraint |  | com.codename1.ui.layouts.mig.DimConstraint | A simple value holder for a constraint for one dimension. | 
FlowLayout | flow layout, wrap layout, flex-wrap, Wrap widget | com.codename1.ui.layouts.FlowLayout | FlowLayout is the default layout manager for Codename One Containers and Forms. | 
FoldAvoidingLayout |  | com.codename1.ui.layouts.FoldAvoidingLayout | Wraps any layout so that its children stay off the hinge of a foldable device. | 
FoldLayout | foldable layout, dual screen layout, hinge aware | com.codename1.ui.layouts.FoldLayout | A two-pane layout that follows the fold of a foldable device. | 
Grid |  | com.codename1.ui.layouts.mig.Grid | Holds components in a grid. | 
GridBagConstraints |  | com.codename1.ui.layouts.GridBagConstraints | Port of the GridBag code from Apache's Harmony | 
GridBagLayout | GridBagLayout, constraint grid | com.codename1.ui.layouts.GridBagLayout | Codename One port of the infamous GridBagLayout based on the Apache Harmony code. | 
GridLayout | grid layout, GridView, LazyVGrid, CSS grid (uniform), equal cells | com.codename1.ui.layouts.GridLayout | The components are arranged in a grid based on available space, all cells in the grid are given exactly the same size which matches the largest preferred size or available space. | 
GroupLayout |  | com.codename1.ui.layouts.GroupLayout | GroupLayout is a LayoutManager that hierarchically groups components to achieve common, and not so common, layouts. | 
InCellGapProvider |  | com.codename1.ui.layouts.mig.InCellGapProvider | An interface to implement if you want to decide the gaps between two types of components within the same cell. | 
Insets |  | com.codename1.ui.layouts.Insets | Port of Insets from Harmony for the use of the GridBag code | 
LayeredLayout | stack layout, overlay, FrameLayout, ZStack, Stack widget, absolute positioning, position absolute, z-order | com.codename1.ui.layouts.LayeredLayout | The LayeredLayout places the components in order one on top of the other and sizes them all to the size of the largest component. | references/ui-components.md
Layout |  | com.codename1.ui.layouts.Layout | Abstract class that can be used to arrange components in a container using a predefined algorithm. | 
LayoutCallback |  | com.codename1.ui.layouts.mig.LayoutCallback | A class to extend if you want to provide more control over where a component is placed or the size of it. | 
LayoutStyle |  | com.codename1.ui.layouts.LayoutStyle | LayoutStyle is used to determine how much space to place between components during layout. | 
LayoutUtil |  | com.codename1.ui.layouts.mig.LayoutUtil | A utility class that has only static helper methods. | 
LC |  | com.codename1.ui.layouts.mig.LC | Contains the constraints for an instance of the LC layout manager. | 
LinkHandler |  | com.codename1.ui.layouts.mig.LinkHandler | (class) | 
MasonryLayout | masonry, staggered grid, pinterest layout, StaggeredGridLayoutManager | com.codename1.ui.layouts.MasonryLayout | Arranges components in equal width columns, putting each one at the top of whichever column is shortest so far: a masonry, staggered or Pinterest-style grid, where tiles keep their own heights and the columns do not l... | 
MigLayout | legacy MigLayout constraint strings (prefer TableLayout or BoxLayout) | com.codename1.ui.layouts.mig.MigLayout | (deprecated) A very flexible layout manager. | 
PlatformDefaults |  | com.codename1.ui.layouts.mig.PlatformDefaults | Currently handles Windows, Mac OS X, and GNOME spacing. | 
TextModeLayout | form layout, labels and fields layout | com.codename1.ui.layouts.TextModeLayout | This is a special case layout specifically designed for com.codename1.ui.InputComponent. | 
UnitConverter |  | com.codename1.ui.layouts.mig.UnitConverter | (class) | 
UnitValue |  | com.codename1.ui.layouts.mig.UnitValue | (class) | 
