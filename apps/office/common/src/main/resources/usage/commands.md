# Quantum Office usage docs

One section per command id; help on a command shows its section.

## edit.undo
screenshot: doc-editor
Takes back the last change. Run it again to step further back; Redo puts a change back.

## edit.redo
screenshot: doc-editor
Puts back the change Undo last took back.

## edit.repeat
Runs the last editing action again at the current caret or selection. Use it to apply the same formatting or insertion to several places without reopening the command.

## edit.paste
Inserts the clipboard contents at the caret, replacing any selected text. Use it after Copy or Cut, including text copied from other applications.

## edit.pasteText
Pastes the clipboard as plain text, dropping fonts, colours and other formatting from the source. Use it when copied text should take on the look of the surrounding paragraph.

## edit.pasteMerge
Pastes the clipboard contents but matches the formatting of the text around the caret. Use it when you want the words from another source without its styling.

## edit.cut
Removes the selected text and places it on the clipboard so you can Paste it elsewhere. It does nothing when nothing is selected.

## edit.copy
Copies the selected text to the clipboard and leaves the document unchanged. Use Paste to place the copy somewhere else.

## edit.formatPainter
Copies the formatting at the caret or selection and arms the painter, so the next text you select receives that look. Use it to make one passage match another without retyping its style.

## edit.copyFormat
Remembers the character formatting of the selection or caret without copying any text. Follow it with Paste formatting to apply that look elsewhere.

## edit.pasteFormat
Applies the formatting remembered by Copy formatting to the current selection. It is unavailable until you have copied some formatting first.

## format.font
Changes the font of the selected text, or of what you type next when nothing is selected. It asks for a font name such as Georgia, and applies it as soon as you confirm.

## format.size
Sets the size of the selected text in points. It asks for a number, for example 14, and applies it to the selection or to the text you type next.

## format.growFont
Makes the selected text one size step larger. Use it to enlarge text quickly without typing an exact point size; Font size sets a precise value.

## format.shrinkFont
Makes the selected text one size step smaller. Use it for quick reductions, or choose Font size to enter an exact point value.

## format.bold
screenshot: doc-editor
Makes the selected text bold, or turns bold off when all of it already is. With nothing selected, what you type next is bold.

## format.italic
Slants the selected text, or removes italics when all of it is already italic. With nothing selected, the text you type next is italic.

## format.underline
Draws a line under the selected text, or removes it when the whole selection is already underlined. With no selection it applies to what you type next.

## format.strikethrough
Draws a line through the selected text to show it as removed or no longer valid. Running it again on struck text removes the line.

## format.subscript
Lowers the selected text below the baseline and shrinks it, as in H2O. Running it again returns the text to normal; it replaces superscript if that was set.

## format.superscript
Raises the selected text above the baseline and shrinks it, useful for exponents and ordinals such as 1st. Running it again returns the text to normal.

## format.color
Sets the colour of the selected text. It asks for a colour name such as red or a hex value like #1a73e8, and applies it to the selection or to what you type next.

## format.highlight
Marks the selected text with a background highlight, like a marker pen. It asks for a colour name or a #rrggbb value; Character shading is the related alternative.

## format.doubleUnderline
Draws two lines under the selected text. Running it again on text that already has it removes the double line.

## format.doubleStrikethrough
Draws two lines through the selected text. Use it for a heavier deletion mark than Strikethrough; running it again removes it.

## format.smallCaps
Shows lowercase letters as smaller capital letters in the selected text, while the stored characters stay unchanged. Running it again turns it off.

## format.allCaps
Displays the selected text entirely in capitals without retyping it. The underlying letters are unchanged, so turning it off restores the original case.

## format.hidden
Hides the selected text so it does not show or print in the normal view. Use it for notes you want to keep in the document without displaying them.

## format.outline
Draws the selected text as hollow letters with only their outline. Running it again returns the text to solid fill.

## format.shadow
Adds a soft shadow behind the selected text. Use it sparingly for titles; running it again removes the shadow.

## format.emboss
Gives the selected text a raised look, as if pressed out of the page. Running it again removes the effect.

## format.engrave
Gives the selected text a sunken look, as if cut into the page. Running it again removes the effect.

## format.spacing
Widens or tightens the gaps between letters in the selection. It asks for a size in points; a positive number expands the text and a negative one condenses it.

## format.position
Raises or lowers the selected text relative to the baseline without shrinking it. It asks for points; a negative number lowers the text.

## format.scale
Stretches or squeezes the width of the selected letters. It asks for a percentage, where 100 is normal width and 150 is half again as wide.

## format.shading
Fills the background behind the selected characters with a colour. It asks for a colour name or #rrggbb value, and is the character-level counterpart of Text highlight.

## format.changeCase
Rewrites the capitalisation of the selected text. It asks for sentence, lower, upper, title or toggle, and changes the actual letters in the document.

## format.clear
Removes all character formatting from the selection, returning it to the plain look of its paragraph style. Use it to undo a mix of fonts, colours and effects at once.

## para.bullets
Turns the selected paragraphs into a bulleted list, or removes the bullets if they already are one. Use Increase indent or Change list level to nest items.

## para.numbering
Turns the selected paragraphs into a numbered list, or removes the numbers if they already are numbered. Numbers update automatically as items are added or removed.

## para.listLevel
Moves the selected list items to another nesting level. It offers Level 1 through Level 9 to choose from, and applies to every paragraph in the selection.

## para.restartNumbering
Starts the numbered list again at 1 from the current paragraph. Use it when a second list continues the numbers of an earlier one by mistake.

## para.setNumberingValue
Makes the current numbered paragraph start at a number you choose, and the following items continue from it. It asks for the number to start at.

## para.outdent
Moves the selected paragraphs one step toward the left margin. In a list it also lifts the items to the outer level.

## para.indent
Moves the selected paragraphs one step away from the left margin. Use it to nest list items or set a quotation apart.

## para.alignLeft
Lines up the selected paragraphs against the left margin with a ragged right edge. This is the usual setting for body text. The shortcut is Cmd+L on a Mac and Ctrl+L elsewhere.

## para.alignCenter
Centres the selected paragraphs between the margins. It is typically used for titles and captions. The shortcut is Cmd+E on a Mac and Ctrl+E elsewhere.

## para.alignRight
Lines up the selected paragraphs against the right margin with a ragged left edge. Use it for dates and signatures. This sets the margin the lines meet, not the reading direction, which is Right to left. The shortcut is Cmd+R on a Mac and Ctrl+R elsewhere.

## para.justify
Stretches each line of the selected paragraphs so both margins are straight, adjusting the spaces between words. The last line of a paragraph stays left aligned. The shortcut is Cmd+J on a Mac and Ctrl+J elsewhere.

## para.rightToLeft
Switches the selected paragraphs between right-to-left and left-to-right reading, for Hebrew or Arabic text. It works in body text and table cells, and the button shows checked when the paragraph at the caret reads right to left.

## para.lineSpacing
Sets the spacing between lines in the selected paragraphs. It asks for a multiple of a line, such as 1.5 for one and a half lines or 2 for double spacing.

## para.addSpaceBefore
Adds a gap above the selected paragraphs, or removes it if they already have one. Use it to separate paragraphs without inserting blank lines.

## para.removeSpaceAfter
Removes the gap below the selected paragraphs so the next paragraph sits directly after them. Use it to tighten lists or address blocks.

## para.keepNext
Keeps the selected paragraph on the same page as the one that follows it. Use it so a heading is never left alone at the bottom of a page.

## para.pageBreakBefore
Makes the selected paragraph always start at the top of a new page. Use it for chapter headings instead of inserting a manual page break.

## para.hangingIndent
Indents every line of the paragraph except the first, which stays at the margin. Running it again on a paragraph that already hangs removes the effect; it suits references and definitions.

## para.sort
Reorders the selected paragraphs alphabetically. It asks whether to sort A to Z or Z to A, and the paragraphs keep their own formatting.

## para.style
Applies a paragraph style to the selected paragraphs. It asks for a style name, such as Heading 1, and the paragraph takes on that style's font and spacing.

## para.normal
Sets the selected paragraphs to the Normal style used for body text. Use it to turn a heading back into ordinary text.

## para.heading1
Makes the selected paragraphs top-level headings. Headings of this level appear in the table of contents.

## para.heading2
Makes the selected paragraphs second-level headings, nested below Heading 1 sections. They appear in the table of contents beneath their parent.

## para.heading3
Makes the selected paragraphs third-level headings, for subsections inside a Heading 2 part. They are listed in the table of contents at the third level.

## edit.find
Searches the document for text you enter and moves to the first match from the caret. If the text is absent, it tells you so; use Find next to continue.

## edit.findNext
Jumps to the next occurrence of the text you last searched for. Use it after Find to step forward through every match.

## edit.findPrevious
Jumps back to the previous occurrence of the text you last searched for. Use it to step backward through matches.

## edit.replace
Replaces the next match of some text with other text. It asks for find=>replacement, for example colour=>color, and changes one occurrence at a time.

## edit.replaceAll
Replaces every occurrence of some text in the document in one step. It asks for find=>replacement; use Replace if you want to review matches individually.

## select.all
Selects the whole document so a command such as Font size or Copy applies to everything.

## select.objects
Selects the floating drawings on the page so they can be moved or removed together. If the document has none, it says so.

## select.similar
Selects all text that has the same formatting as the text at the caret. Use it to change every instance of a look in one go.

## caret.wordLeft
Moves the caret to the start of the previous word. Use it to travel through text faster than character by character.

## caret.wordRight
Moves the caret forward to the start of the following word, so you can step through a sentence one word at a time instead of one letter.

## caret.paraUp
Moves the caret to the start of the current paragraph, or to the start of the previous one if it is already there.

## caret.paraDown
Moves the caret to the start of the following paragraph, skipping the rest of this one. Run it repeatedly to step through a document a paragraph at a time.

## caret.docStart
Moves the caret to the very beginning of the document, wherever you are. Handy after editing near the end; nothing is selected or changed.

## caret.docEnd
Moves the caret to the very end of the document, ready for new text.

## text.insert
Inserts text at the caret, replacing any selection. It asks for the text and is mainly useful when driving the editor from the command bar.

## insert.photoText
Takes a photo of printed text and inserts the recognised words as paragraphs at the caret. It opens the camera and asks you to capture the page; the result can then be edited like typed text.

## text.newParagraph
Ends the current paragraph and starts a new one at the caret, as pressing Enter does. Text after the caret moves into the new paragraph.

## text.tab
Inserts a tab character at the caret, advancing to the next tab stop. Use it to line up text in columns.

## text.backspace
Deletes the selection, or the character before the caret when nothing is selected.

## text.delete
Deletes the selection, or the character after the caret when nothing is selected.

## text.deleteWordBack
Deletes from the caret back to the start of the word before it. Use it to remove a whole word in one step.

## text.deleteWordForward
Deletes from the caret forward to the end of the next word.

## para.moveUp
Swaps the current paragraph with the one above it, carrying its formatting along. Use it to reorder text without cutting and pasting.

## para.moveDown
Swaps the current paragraph with the one below it, carrying its formatting along.

## select.word
Selects the word at the caret. Use Extend selection to grow the selection step by step from there.

## select.column
Switches to selecting a rectangular block of text across lines instead of a continuous run. Use it to work on a column of aligned text.

## select.sentence
Selects the sentence around the caret, from its first word to its closing punctuation.

## select.paragraph
Selects the whole paragraph that contains the caret, so formatting commands apply to all of it.

## caret.home
Moves the caret to the beginning of the line it is on. Use it to add text at the front of a line; nothing is selected or changed.

## caret.end
Moves the caret to the end of the line it is on, after the last character. Use it to keep typing at the end of a line without reaching for the pointer.

## caret.pageUp
Moves the caret up by about one screen of text.

## caret.pageDown
Moves the caret down by about one screen of text.

## select.extend
Grows the selection a step each time you run it, from the word to the sentence, then the paragraph and onward. Use it to select a passage without dragging.

## text.lineBreak
Starts a new line inside the same paragraph without beginning a new paragraph. Use it for addresses or verse where the line should keep the paragraph's formatting.

## text.toggleUnicode
Switches between a character and its hexadecimal Unicode code at the caret. Use it to find out a character's code or to type one by its code.

## edit.goBack
Moves the caret back to where you last edited, and cycles through earlier editing positions each time you run it. Use it to return after scrolling away to look something up.

## view.editLayouts
Switches the deck to editing its slide layouts, as Keynote's View > Edit Slide Layouts does: the navigator lists the master and the deck's layouts, and the canvas edits the selected one with each placeholder labelled by its role. Changes stay apart from the deck until you finish; choosing the command again (or Done) applies them all to every slide that uses those layouts as one step you can undo, and Cancel leaves the deck as it was.

## view.gridlines
Shows or hides the light grid lines around table cells so borderless tables are easier to work in. It affects only the view, not the printed page.

## insert.pageBreak
Inserts a page break at the caret so the following text starts on a new page.

## text.columnBreak
Inserts a column break at the caret so the following text starts at the top of the next column. It matters in a section laid out in two or more columns.

## insert.blankPage
Inserts an empty page at the caret, pushing the following text onto the page after it.

## insert.table
Inserts a table at the caret. It asks for rows x columns, such as 3x4, and creates empty cells you can type into.

## table.fromText
Turns the selected paragraphs into a table with one row per paragraph. Each paragraph is split into cells at its tabs, or at commas when it has no tab. It does nothing when the selection touches an existing table or anything that is not a paragraph.

## table.quick
Offers three sample tables to insert after the caret's block: a tabular list, a matrix and a calendar grid. They hold placeholder text, not live data, so replace it with your own.

## insert.spreadsheet
Embeds a new spreadsheet in the document at the caret. Use it when you want calculations or a data grid inside the document rather than a plain table.

## insert.object
Embeds another kind of file at the caret. It asks you to choose Document, Spreadsheet, Presentation or Drawing and inserts an empty one you can open and edit.

## insert.picture
screenshot: doc-insert-menu
Places a picture from your files at the caret. Right click the page (long press on a phone) to open the Insert menu there.

## insert.canvas
Embeds a new drawing at the caret. Use it for sketches and diagrams that you draw directly in the page.

## insert.slides
Embeds a new slide deck at the caret. Use it to carry a short presentation inside the document.

## insert.link
Turns the selected text into a link to a web address, or inserts a link at the caret. It asks for the address to open.

## insert.removeLink
Removes the link from the text at the caret but keeps the words. Use it when a link should become plain text.

## insert.comment
Starts a comment thread on what is selected: the selected text in a document, the selected cell in a sheet, the slide or selected object in a deck, the drawing or selected object in a drawing. It asks for the comment's text and opens the Comments pane on the new thread. Adding, replying, resolving and deleting are each one step for Undo, and reach everyone editing the file together.

## insert.header
Adds a header to the page top, repeated on every page. It asks for the header's text and replaces any existing header text.

## insert.footer
Adds a footer to the page bottom, repeated on every page. It asks for the footer's text and replaces any existing footer text.

## insert.editHeader
Moves the caret into the page header so you can change its text and insert fields such as the page number. Use Close header and footer to go back to the body.

## insert.editFooter
Moves the caret into the page footer so you can edit it, for example to add a page number. Use Close header and footer to go back to the body.

## insert.closeHeader
Leaves the header or footer and returns the caret to the main text of the document.

## insert.removeHeader
Deletes the header from the document so no page shows one.

## insert.removeFooter
Deletes the footer from the document so no page shows one.

## insert.pageNumber
Inserts a field that shows the current page number, normally into the header or footer. The number updates by itself as pages change.

## layout.differentFirstPage
Lets the first page have its own header and footer, separate from the rest. Use it for a title page that should not show a page number.

## insert.dateTime
Inserts the current date and time at the caret as text. It records the moment you run it and does not update later.

## insert.field
Inserts a field that the document calculates, such as PAGE or DATE. It asks for the field instruction; Update fields refreshes the result later.

## insert.docProperty
Inserts a field showing the document's title at the caret. The text follows the title property, so it changes when the title does.

## insert.textFromFile
Inserts the text of another file from your device at the caret. It asks you to choose the file and adds its content in place.

## insert.symbol
Inserts a special character at the caret. It asks for the character, which is useful for signs not on the keyboard.

## text.nbsp
Inserts a space that never breaks across lines, so words on either side stay together, as in 10 km.

## text.nbHyphen
Inserts a hyphen that never causes a line break at that point. Use it in codes and phone numbers that must stay on one line.

## text.optionalHyphen
Marks a place where a long word may be split across lines. The hyphen shows only if the word actually breaks there.

## layout.margins
Sets the page margins. It asks for a margin in points and applies it to the document's pages.

## layout.orientation
Switches the pages between portrait and landscape. It asks which you want, and the page dimensions swap accordingly.

## layout.size
Sets the paper size of the document. It offers Letter, A4, Legal, A5 and B5.

## layout.columns
Lays the text out in columns. It asks for 1, 2 or 3; use Column break to end a column early.

## layout.break
Inserts a break at the caret. It offers a page break, a section break that starts a new page, or a continuous section break that stays on the same page.

## para.indents
Sets the left indent of the selected paragraphs. It asks for the indent in points.

## para.spacing
Sets the space before and after the selected paragraphs. It asks for two values in points, before then after, for example 6, 12.

## insert.subDocument
Links another document after the caret as a sub-document of this master document, the way a book links its chapter files. Its content is shown in place and is read-only; headings in it are numbered and listed in a table of contents with the master's own. Saved as a linked section in OpenDocument (a master document, .odm) and as a sub-document link in Word, which keeps no copy of the content.

## subDocument.update
Reads the sub-document the caret is in again from its file, or every sub-document and every INCLUDETEXT field when the caret is in none (a field naming a bookmark takes only that bookmark's text, and a locked field keeps its result). A file that cannot be found keeps its link and the content it last showed. A relative link is found from the open document's folder; in an OpenDocument file it is found from the file itself, so ../chapter.odt is the file beside it.

## subDocument.open
Opens the file of the sub-document the caret is in in a tab of its own, as File > Open does, to edit it there. The Document tab of the inspector lists every sub-document with its own Update, Open and Unlink.

## subDocument.unlink
Ends the link of the sub-document the caret is in: its content becomes this document's own, editable text.

## subDocument.chapters
Lists the headings of every sub-document, grouped by file, and moves the caret to the one chosen.

## references.toc
Inserts a table of contents at the caret, built from the document's headings with their page numbers. Use Update table after the text changes.

## references.updateToc
Refreshes the table of contents so its entries and page numbers match the current headings.

## references.removeToc
Deletes the table of contents from the document. The headings themselves are untouched.

## references.addText
Chooses whether the current paragraph appears in the table of contents. It offers Do not show, or level 1, 2 or 3, and sets the paragraph's style to match.

## references.footnote
Adds a footnote at the caret, with a numbered mark in the text and the note at the bottom of the page. It asks for the note's text.

## references.endnote
Adds an endnote at the caret, with a numbered mark in the text and the note collected at the end of the document. It asks for the note's text.

## references.researcher
Looks up a topic and offers the result to add to the document. It asks for the topic to look up and tells you if the lookup is unavailable.

## references.nextFootnote
Moves the caret to the next footnote in the document. Use it to review notes in order.

## references.updateFields
Recalculates every field in the document, such as page numbers and the table of contents, so they show current values.

## references.notes
Lists all footnotes and endnotes in the document so you can read them together and jump to one.

## references.noteOptions
Chooses how notes are numbered. It asks for 1, a, i or *, meaning digits, letters, Roman numerals or asterisks.

## references.citation
Inserts a citation at the caret that points to a source. It asks for a source tag, or for author; title; year to create the source as you cite it.

## references.sources
Adds a source to the document's list of references. It asks for author; title; year; publisher; address, separated by semicolons.

## references.citationStyle
Sets the format used to display citations and the bibliography. It asks for APA, MLA or IEEE.

## references.bibliography
Builds a list of the sources you have cited and inserts it at the cursor. Use it at the end of a paper once the citations are marked.

## references.caption
Adds a numbered caption such as "Figure 1" to the selected figure or table. It asks for the caption text and numbers it in order with the others.

## references.tableOfFigures
Inserts a list of every captioned figure with its page number at the cursor. Run Update table of figures after you add or reorder captions.

## references.updateFigures
Rebuilds the table of figures so it matches the current captions and page numbers. Use it after editing captions or moving content.

## references.markEntry
Flags the selected text as an index entry. It asks for the entry wording, which Insert index later collects with page numbers.

## references.index
Collects all marked entries into an alphabetical index at the cursor, each with its page number. Mark entries first, or the index will be empty.

## references.updateIndex
Regenerates the index after you mark more entries or the text moves to other pages. It replaces the existing index in place.

## references.markCitation
Marks the selected text as a legal citation for the table of authorities. It asks for the citation text to record.

## references.tableOfAuthorities
Inserts a table listing every marked citation with the pages it appears on. Mark your citations first.

## references.updateAuthorities
Refreshes the table of authorities so its entries and page numbers match the current document.

## insert.bookmark
Names the spot at the cursor so you can jump or link to it later. It asks for a bookmark name, which Cross-reference can then use.

## insert.crossReference
Inserts the text of an existing bookmark at the cursor. It asks for the bookmark name, so create the bookmark first.

## equation.number
Inserts an equation with its own sequence number beside it. It asks for the equation written in linear format, such as (a+b)/c.

## insert.dropCap
Turns the first letter of the current paragraph into a large initial letter. It asks for none to remove it, dropped to sink it into the text, or margin to hang it outside.

## insert.coverPage
Adds a ready-made cover page at the start of the document. It asks you to pick the Classic, Banded or Minimal design.

## insert.signatureLine
Inserts a line for someone to sign, with the signer's name below it. It asks for the name, a comma, then the title, such as Jane Doe, Director.

## insert.icon
Inserts a small symbol picture at the cursor. It asks for an icon name such as Star or Heart.

## insert.quickParts
Reuses snippets of text you save. Give it a name: if the selection exists it is saved under that name, otherwise the part saved under that name is inserted.

## insert.autoText
Stores and recalls frequently typed text. Enter a name to save the selection under it, or to insert the entry already saved under it.

## mailings.start
Opens a menu of merge kinds: Letters, Envelopes, Labels and Normal document. Letters starts a letter merge on the open document: with no recipient list loaded it first asks for one (a CSV file name, or the rows with a header), then goes back to the first record and shows the field codes, ready for you to add merge fields and preview. Envelopes and Labels replace the document after asking you to confirm, or on the command line only as replace:envelopes or replace:labels (see those commands), and Normal document turns the merge off and drops the loaded recipient list.

## mailings.recipients
Loads the recipient list. Type CSV text with a header row of column names first, or the name of a .csv file in the app's home folder. The list needs a header and at least one record; loading it starts the preview over at the first record.

## mailings.editRecipients
Changes one value in the loaded recipient list. Type the record number (counting from 1), the column name and the new value, separated by commas; commas after the column belong to the value. It needs a loaded recipient list.

## mailings.envelopes
Replaces the whole document with an envelope addressed to the current recipient. With no recipient list loaded it asks for the address instead. When the document has content it first asks you to confirm the replacement; Undo brings the document back. From the command line, which cannot ask, a document with content is replaced only when the argument starts with replace: (for example replace:Ada|London); without it the command refuses and changes nothing.

## mailings.labels
Replaces the whole document with a sheet of address labels, one per recipient, three across. From the command line you can give 1 to 4 labels across. It needs a loaded recipient list. When the document has content it first asks you to confirm the replacement; Undo brings the document back. From the command line, which cannot ask, a document with content is replaced only when the argument starts with replace: (for example replace:Ada|London); without it the command refuses and changes nothing.

## mailings.highlightFields
Turns a shaded background on or off behind the merge fields already in the document, so you can see which text the merge will replace. Fields inserted afterwards are shaded the next time you turn it on.

## mailings.addressBlock
Inserts an address block merge field at the caret, which the merge fills with the recipient's name and address.

## mailings.greetingLine
Inserts a greeting line merge field at the caret: the word Dear followed by the recipient's name. From the command line you can give a different salutation.

## mailings.insertField
Shows the columns of the loaded recipient list and inserts the one you pick as a merge field at the caret. With no list loaded it says so; from the command line you can name any column.

## mailings.rules
Inserts a Skip record if field at the caret. Type column = value; during the merge, records whose column holds that value are left out.

## mailings.matchFields
Tells the merge which of your columns stands for a standard field, such as the name used by the address block. Type column = field name. It needs a loaded recipient list and an existing column.

## mailings.preview
Turns the preview on or off. On, each merge field shows the current recipient's value; off, it shows the field name. It needs a loaded recipient list to turn on.

## mailings.next
Moves the preview to the next recipient and turns the preview on. It stops at the last record.

## mailings.previous
Moves the preview to the previous recipient and turns the preview on. It stops at the first record.

## mailings.findRecipient
Moves the preview to the next recipient, starting from the current one, that contains your text in any column. It reports when no recipient contains it.

## mailings.checkErrors
Lists the merge fields in the document that have no matching column in the recipient list, or reports no merge errors. It needs a loaded recipient list.

## mailings.finish
Merges every recipient. One combined document replaces the document with all the merged copies in turn; A document per record saves merge-1.docx, merge-2.docx and so on in the app's home folder. It runs Check for errors first and stops if a field has no column.

## fields.toggleCode
With the caret on a field, switches that field between its result and its code, such as DATE or PAGE. Elsewhere it switches every field in the document: to codes if none shows its code, otherwise back to results.

## view.fieldCodes
Shows or hides field codes, the same as Toggle field codes: the field at the caret if there is one, otherwise every field in the document.

## fields.setCode
Changes the code of the field at the caret. It asks for the new code, such as DATE or PAGE, then recalculates the document's fields. It says so when the caret is not on a field.

## fields.unlink
Replaces the field at the caret, or every field in the selected paragraphs, with plain text holding its current result, so it no longer updates.

## fields.lock
Locks the field at the caret, or every field in the selected paragraphs, so updating fields leaves its result alone. Unlock field reverses it.

## fields.unlock
Unlocks the field at the caret, or every field in the selected paragraphs, so it recalculates again when fields are updated.

## fields.next
Moves the caret to the next field in the document. It does nothing when the document has no fields.

## fields.previous
Moves the caret to the field before it in the document. Next field goes forward.

## insert.equation
Inserts a math equation at the cursor. It asks for the equation in linear format, such as (a+b)/c, and typesets it.

## equation.structure
Rewrites the equation at the caret. It shows the current linear text, such as (a+b)/c, for you to change, and replaces the formula with what you confirm. It says so when the caret is not on an equation.

## equation.inputFormat
Turns LaTeX input on or off. On, the equation commands read what you type as LaTeX-style commands such as \frac{a}{b}; off, as linear text with symbols. From the command line, give unicode or latex.

## equation.convert
Switches the equation at the caret between the one-line linear form and the stacked professional layout. From the command line, give linear or professional.

## equation.display
Switches the equation at the caret between sitting inline in a line of text and standing alone as a display equation on its own line. From the command line, give inline or display.

## equation.justify
Aligns the display equation at the caret on its line: pick Left, Center or Right.

## equation.normalText
Adds upright text, such as a word or a unit, to the equation at the caret instead of math italics. The text cannot contain double quotes.

## equation.insertStructure
Opens a list of math structures, such as a fraction, a superscript, a square root, a sum, an integral or a matrix, and adds the one you pick to the equation at the caret.

## equation.insertSymbol
Opens a list of math symbols, such as alpha, infinity or sum, and adds the one you pick to the equation at the caret. From the command line, give the symbol's name.

## table.draw
Splits the cell at the caret in two by drawing a line through it. It asks whether the line is vertical or horizontal; a new column or row is added and the cells of the rest of that line are merged across it, so only this cell is divided. A merged cell is divided in half.

## table.eraser
Joins the cell at the caret with the one to its right or below it, combining their text. It asks for right or down. It refuses when there is no cell there or the two cells are not the same size.

## table.borderPainter
Sets the border of the cell at the caret. It asks for a pen width in points (0 to 12) and an optional six-digit hex color, such as 1.5 ff0000; the color is black when left out.

## table.rtl
Switches the table at the caret between left-to-right and right-to-left column order, as for Arabic or Hebrew. Run with no argument it flips the current setting; given on or off it sets it.

## table.textDirection
Changes how the text of the cell at the caret runs. With no argument it steps through horizontal, down (top to bottom) and up (bottom to top); given horizontal, down or up it sets that one.

## table.newStyle
Creates a reusable table style and applies it to the table at the caret. It asks for a style name, optionally followed by header, band and first-column colors as six-digit hex values (a dash for none). A name already used by a built-in style is refused.

## table.modifyStyle
Changes the colors of the custom style of the table at the caret, for every table that uses it. It asks for header, band and first-column colors as hex values, such as 1f4e79 deeaf6 -; a dash removes a color and a missing one stays as it was. A table with no custom style is told to create one first.

## table.deleteStyle
Removes a custom table style from every table that uses it. It asks for the style name; leave it empty to remove the style of the table at the caret. It reports when no table uses the style.

## insert.smartArt
Inserts a diagram built from a text outline. It asks for a layout: List, Process, Cycle, Hierarchy or Pyramid.

## insert.chart
Inserts a chart with sample data you can edit afterward. It asks for a type: Column, Bar, Line or Pie.

## smartArt.addShape
Adds one more shape to the selected diagram. It asks for the text the new shape should show.

## smartArt.promote
Moves a diagram item up one level in the outline. It asks for the item's line number, counting from 1.

## smartArt.demote
Moves a diagram item one level deeper, under the item above it. It asks for the line number, counting from 1.

## smartArt.removeShape
Deletes one shape from the diagram. It asks for the line number of the item to remove, counting from 1.

## smartArt.editShape
Changes the text of one diagram shape. It asks for the line number, a space, then the new text.

## smartArt.textPane
Rewrites the whole diagram from one line of text. It asks for items separated by semicolons, with a greater-than sign making an item one level deeper.

## smartArt.layout
Redraws the same diagram content in a different arrangement. It asks for List, Process, Cycle, Hierarchy or Pyramid.

## smartArt.colors
Recolors the diagram with a preset palette. It asks for Blue, Colorful, Green, Orange or Gray.

## smartArt.reset
Discards your formatting changes to the diagram and returns it to the default look of its layout.

## chart.type
Redraws a chart as another kind, keeping its data. In a document it offers Column, Bar, Line, Pie, Area, Doughnut, Scatter, Radar or Combo and works on the chart in the paragraph at the caret, or the first chart in the document. In a spreadsheet it offers every kind the sheet draws (Column, Bar, Line, Pie, Scatter, Area, Bubble, Radar, Histogram and Combo) and works on the selected chart. On a slide it offers Column, Bar, Line, Area, Pie, Doughnut or Combo and works on the selected chart, keeping its 3D view, axis scale, point colors and name. It is unavailable when there is no chart to change.

## chart.editData
Replaces the data of the chart in the document (the one at the caret, else the first). It asks with the current data filled in, rows separated by semicolons and cells by commas, the first row naming the series. It needs the series row and at least one row of values.

## chart.title
Sets the heading shown above a chart: in a document the chart at the caret, else the first; in a spreadsheet or a slide the selected chart. It asks for the title, filled in with the current one; leave it empty for no title.

## chart.legend
Turns the key that names each series of a chart (in a document the chart at the caret, else the first; in a spreadsheet or a slide the selected chart) on when it is off and off when it is on. Given the argument on or off, it sets that instead. A spreadsheet saved as XLSX keeps the choice.

## chart.dataLabels
Turns the value printed on each bar, point or slice of a chart (in a document the chart at the caret, else the first; in a spreadsheet or a slide the selected chart) on when it is off and off when it is on. Given the argument on or off, it sets that instead.

## chart.grouping
Sets how the series of a chart (in a document the chart at the caret, else the first; in a spreadsheet or a slide the selected chart) sit together: Side by side, Stacked, or Stacked to 100%. Only column, bar, line and area charts stack; other kinds keep the choice and draw as before. Given one of those names as the argument, it sets it directly.

## chart.trendline
Draws a trendline through each series of a chart (in a document the chart at the caret, else the first; in a spreadsheet or a slide the selected chart): None, Linear, Exponential or Moving average (a moving average keeps the chart's period, two values unless the file set another). A stacked chart draws none, as Office does. Given one of those names as the argument, it sets it directly.

## chart.secondaryAxis
Plots the line series of a combo chart (in a document the chart at the caret, else the first; in a spreadsheet or a slide the selected chart) against a second value axis on the right, so series of very different sizes can share the chart; on other kinds it is kept and draws nothing. Without an argument it turns the axis on when it is off and off when it is on; given on or off, it sets that instead.

## draw.select
Returns to normal pointer mode, so tapping selects and moves things rather than drawing ink.

## draw.pen
Starts freehand drawing with a pen. It asks for the ink color as #rrggbb, and your strokes are kept as drawing objects.

## draw.pencil
Starts freehand drawing with a thin pencil line. It asks for the color as #rrggbb.

## draw.highlighter
Draws wide, see-through strokes for marking text. It asks for the color as #rrggbb.

## draw.addPen
Defines a pen of your own. It asks for a color as #rrggbb and a width in points, then draws with it.

## draw.eraser
Switches to erasing mode, so strokes you drag across are removed from your ink.

## draw.lasso
Lets you draw a loop around ink strokes to select them together, so you can move or delete them.

## draw.inkToShape
Replaces rough hand-drawn strokes with a clean geometric shape. It tells you if there is no ink to convert.

## draw.replay
Plays your ink strokes back in the order you drew them. It needs ink in the document.

## review.hideInk
Toggles the display of all ink drawings, so you can read the text underneath without deleting anything.

## arrange.group
Combines the selected objects so they move together, or splits a group apart again. It asks for group or ungroup.

## arrange.rotate
Turns the selected object a quarter turn. It asks for right or left.

## arrange.rotation
Sets an exact angle for the selected shape. It asks for degrees, measured clockwise.

## shape.textDirection
Changes the direction of the text inside the selected shape, such as turning it sideways.

## layout.textDirection
Sets which way text runs in the selected object or section. It asks for horizontal, down or up.

## review.spelling
Finds the next misspelled word or grammar problem from the cursor and selects it so you can fix it. It wraps around to the start of the document.

## review.wordCount
Shows counts for the document, including words, characters and paragraphs, in a message box.

## comment.reply
Adds a reply to the comment thread at the caret or selection, or to the thread chosen in the Comments pane. It asks for the reply's text.

## comment.resolve
Marks the current comment thread as resolved, or reopens it if it was resolved. Resolved threads stay in the file and show under All in the Comments pane.

## comment.delete
Removes the current comment thread with all its replies. Undo brings it back.

## view.comments
Opens the Comments pane beside the editor: every thread with its replies, filtered to open or all, each with the text, cell, slide or object it is on. Clicking a thread's anchor goes to it.

## review.previousComment
Jumps backward to the comment before the cursor. It is unavailable when the document has no comments.

## review.nextComment
Jumps forward to the next comment after the cursor. It is unavailable when the document has no comments.

## review.trackChanges
Turns tracking on or off. While it is on, your edits are recorded as changes that others can accept or reject.

## review.accept
Keeps the tracked change at the cursor and removes its markup. The cursor must be inside a change.

## review.reject
Undoes the tracked change at the cursor, restoring the original text. The cursor must be inside a change.

## review.acceptAll
Accepts every tracked change in the document in one step. It is unavailable when there are none.

## review.rejectAll
Reverts every tracked change in the document in one step, restoring the original text.

## review.previousChange
Moves the cursor back to the tracked change before it, so you can review edits one by one.

## review.nextChange
Moves the cursor forward to the next tracked change in the document.

## review.thesaurus
Replaces the word at the cursor with another you supply. It asks for the replacement word, and the cursor must be in a word.

## review.editor
Shows a report of writing issues found in the document, such as spelling and style problems.

## review.readAloud
Reads the document out loud using the device's speech. Choose it again to stop while it is speaking.

## review.language
Sets the language used to check spelling. It asks for a language code such as en, or lists the installed ones.

## review.markup
Chooses how much markup the document shows. It asks for all, simple, none or original.

## review.showMarkup
Shows or hides comments in the margin of the document. The button stays highlighted while they are shown.

## review.changes
Opens a list of every tracked change with its author, so you can review them in one place.

## review.trackingOptions
Offers the author name that signs your changes and comments, and lets you lock tracking so it cannot be turned off.

## review.compare
Marks the differences between this document and another version as tracked changes. It asks for the path of the other version.

## review.combine
Merges the changes from another copy into this document. It asks for the path of the other copy.

## review.restrict
Limits what readers can do to the document. It asks for none, readOnly, comments or trackedChanges.

## file.info
Shows the file's name, kind, full path (with a button to copy it), size, dates and location, with counts of its pages, words, slides, cells or dimensions.

## file.stats
Shows summary facts about the document, such as its paragraph, word and character counts.

## file.inspect
Reports hidden content in the document before you share it, including comments, tracking state, headers and footers, and the title.

## file.accessibility
Checks the document for barriers to readers, such as pictures without alt text and missing headings, and reports the counts.

## file.compatibility
Tells which file formats keep every feature of this document and which lose comments, changes or formatting.

## edit.undoTo
Reverses several recent edits at once. It asks for the number of steps to undo.

## insert.horizontalLine
Inserts a rule that spans the width of the page at the cursor, to separate sections of text.

## file.properties
Sets the document's title, which is stored with the file. It asks for the title.

## file.protect
Locks the document against casual changes. It asks for final to mark it finished, or editable to allow editing again.

## layout.pageSetup
Sets the paper size and margin for the document. It asks for width, height and margin in points, such as 612 792 72.

## layout.verticalAlign
Positions the text of the page between its top and bottom margins. It asks for top, center or bottom.

## file.autosave
Turns automatic saving on or off. It asks for on or off.

## file.versions
Keeps named snapshots of the document. It asks for save NAME to store one, or restore N to go back to a numbered version.

## file.printMarkup
Writes a PDF of the document that includes comments and tracked changes. It asks for the PDF file to write.

## file.recover
Discards your unsaved edits and returns to the version that was opened. It asks you to confirm with yes.

## file.saveTemplate
Stores the current document as a reusable template. It asks for the template's name.

## file.newFromTemplate
Starts a new document from a saved template. It asks for the template's name.

## tools.templates
Lists and removes your saved templates. It asks for delete NAME to remove one.

## file.options
Changes document-wide settings. It asks for autosave on or autosave off.

## edit.pasteSpecial
Pastes the clipboard with control over formatting. It asks for source to keep it, text for plain text, merge to adopt the destination style, or formatting.

## edit.clipboardPane
Lists recent copied items so you can paste an earlier one. It asks for the number of the item, 1 being the newest.

## edit.advancedFind
Finds text with extra options. It asks for the text, optionally followed by case: to match capitals or word: to match whole words.

## format.fontDialog
Sets several font properties of the selection at once. It asks for family, size, then bold, italic or underline, such as Serif 14 bold.

## format.textEffects
Applies a special text effect to the selection. It asks for outline, shadow, emboss, engrave, smallcaps, allcaps or hidden.

## list.define
Creates a new list style and applies it. It asks for bullet followed by a character, or number followed by a format and start, such as number a 3.

## developer.richText
Inserts a rich text content control at the caret: a box a reader types formatted text into. Use it in forms and templates.

## developer.plainText
Inserts a plain text content control at the caret, a box for unformatted text in a form or template.

## developer.picture
Inserts a picture content control at the caret, a placeholder that marks where a picture goes in a template.

## developer.buildingBlock
Inserts a building block gallery content control at the caret, tied to the Quick Parts gallery.

## developer.checkBox
Inserts a check box content control at the caret, a box the reader can tick or untick.

## developer.comboBox
Inserts a combo box content control at the caret. It asks for the choices, comma separated; a reader can pick one or type their own.

## developer.dropDown
Inserts a drop-down list content control at the caret. It asks for the choices, comma separated; a reader picks one of them.

## developer.datePicker
Inserts a date picker content control at the caret, where the reader enters a date.

## developer.repeatingSection
Inserts a repeating section content control at the caret. It asks for the items of the section, comma separated.

## developer.designMode
Turns design mode on or off. On, every content control in the document shows its boundary and tag, so you can see and edit the controls themselves.

## developer.properties
Edits the content control at the caret. It shows its tag, title and placeholder, comma separated, for you to change. It says so when the caret is not on a control.

## design.pageColor
Fills the background of every page with a color. It asks for #RRGGBB, prefilled with the current one, or none to clear it.

## design.pageBorders
Draws a frame around each page. It asks for a width in points, above 0 and up to 12, and a color, written as "2, #336699"; a width alone gives a black frame, and none removes it.

## layout.pageNumberFormat
Chooses how page numbers are written and where they start. It asks for a format of 1, i, I, a or A and an optional start, as "i 3".

## hf.position
Sets how far headers and footers sit from the page edge. It asks for two distances in points, as "20, 24", or auto.

## layout.lineNumbers
Numbers the lines of text down the margin. It asks for a number of lines between each count, or none to remove them.

## format.phonetic
Adds pronunciation text above the selected characters, as used in East Asian writing. It asks for the guide text, or none to remove it.

## format.enclose
Draws a shape around the selected characters. It asks for circle, square or none.

## para.asianTypography
Controls how East Asian punctuation is spaced. It asks for compress punctuation on or off.

## layout.documentGrid
Lays text on a grid of lines and characters, used in East Asian documents. It asks for lines per page and characters per line, as "36 40", or none.

## layout.hyphenation
Controls whether long words are split at line ends. It asks for automatic or none.

## layout.sectionRtl
Makes the current section run right to left, as for Arabic or Hebrew. It asks for on or off.

## design.theme
Applies a coordinated set of colors and fonts to the whole document, keeping its style set, paragraph spacing and effects. It opens a list of themes: Office, Retrospect, Slice, Facet, Ion, Organic and Gray. Shapes colored from the old palette move to the same entry of the new one.

## design.wizard
Restyles the whole document with a ready-made design, as one undo step. On screen it opens the design wizard; a macro or an assistant names the design: Classic, Modern, Report, Academic or Editorial.

## design.themeColors
Changes only the color scheme of the document's theme, keeping its fonts. It opens a list of schemes: Office, Retrospect, Slice, Facet, Ion, Organic and Gray.

## design.themeFonts
Changes the heading and body fonts of the document's theme. It opens a list of pairs such as Calibri Light / Calibri or Arial / Arial; a macro or an assistant can also give any two fonts as "Georgia / Arial".

## design.styleSet
Switches the look of all the built-in styles at once. It opens a list: Default, Basic, Elegant, Distinctive, Minimalist or Casual.

## design.paragraphSpacing
Applies a preset for the space around paragraphs and lines. It opens a list: Default, No Paragraph Space, Compact, Tight, Open, Relaxed or Double.

## design.effects
Chooses the shadow and edge effects used by shapes in the theme. It opens a list: Office leaves shapes alone, Subtle removes shadows, Shadowed adds one and Intense adds one and a heavier outline.

## design.setDefault
Saves the document's current theme, style set, paragraph spacing and effects as the default for new documents, and says so. It saves at once and asks nothing; a macro or an assistant passes any value. Existing documents are not changed.

## layout.differentOddEven
Lets odd and even pages have different headers and footers, which suits two-sided printing. Choose it again to switch back.

## layout.linkToPrevious
Makes this section's header and footer follow the previous section's, so a change applies to both. Choose it again to separate them.

## design.watermark
Puts faint text behind the content of every page, such as DRAFT. It asks for the watermark's text, or none to remove it.

## hf.previous
Moves editing to the previous section's header, so you can set it up separately.

## hf.next
Moves editing to the next section's header, so you can set it up separately.

## styles.create
Saves the formatting of the current paragraph as a new named style. It asks for the style's name.

## styles.modify
Changes a style's formatting for every paragraph that uses it. It asks for the style name, a colon and its formatting.

## styles.updateToMatch
Redefines a style to look like the selected text, so all paragraphs in that style follow. It asks for the style to update.

## styles.manage
Lists the styles in the document or deletes one. It asks for list, or remove followed by a style name.

## format.charStyle
Applies a named character style to the selected text. It asks for the style name, or none to clear it.

## view.zoomIn
Makes the document larger on screen so small text is easier to read. It changes only the view.

## view.zoomOut
Makes the document smaller on screen so more of the page fits. It changes only the view.

## view.zoom100
Resets the view to actual size, with no enlargement or reduction. View, Actual Size (Cmd+0) does the same in every editor; on a slide, actual size is the whole slide in view.

## view.pageWidth
Scales the view so the whole width of the page fits the window, the most comfortable size for reading and typing on a small screen.

## view.zoom
Offers 50%, 75%, 100%, 125%, 150%, 200% and Fit, or takes a percentage (25 to 400) or fit on the command line, and magnifies or shrinks the view to it. Only the view changes; the printed size of the document stays the same. The zoom button at the right of the status bar opens the same menu in every editor, and a spreadsheet's sheet tabs grow and shrink with the sheet.

## view.navigationPane
Shows or hides a side panel with the document's headings, for jumping around a long document.

## edit.goto
Asks for a page number and scrolls the document so that page is in view, with the caret at its start. Faster than scrolling through a long file.

## view.format
Opens the Format inspector beside the slide, with the controls for whatever is selected: the slide's background and layout, or a shape's fill, border, text and arrangement. Its header switches between the selection's Style, Text and Arrange, and each section folds open or closed with the triangle beside its title, staying as you left it. Choosing it again while it shows hides the inspector.

## view.animate
Opens the Animate inspector beside the slide, with the slide's transition and the build effects of the selected object and the order they play in. Choosing it again while it shows hides the inspector.

## view.document
Opens the Document inspector beside the slide, with the settings of the whole presentation: its slide size, whether presenter notes show, and how many slides it has. Choosing it again while it shows hides the inspector.

## view.readMode
Shows the document for comfortable reading, with editing tools out of the way.

## view.printLayout
Shows pages as they will print, with margins, headers and footers. This is the normal editing view.

## view.webLayout
Shows the document as a continuous web page without page breaks.

## view.draft
Shows a simplified view with the text only, for fast editing without page layout details.

## view.numeral
Chooses which digit shapes are displayed. It asks for arabic, hindi or context.

## view.onePage
Zooms the view so one whole page is visible at once.

## table.insertRowAbove
Adds an empty row above the row containing the cursor.

## table.insertRowBelow
Adds an empty row below the row containing the cursor.

## table.insertColumnLeft
Adds an empty column to the left of the cursor's column.

## table.insertColumnRight
Adds an empty column to the right of the cursor's column.

## table.deleteRow
Removes the row containing the caret, with its contents. When it is the table's only row the whole table is removed.

## table.deleteColumn
Removes the column containing the caret, with its contents. When it is the table's only column the whole table is removed.

## table.deleteTable
Removes the whole table that contains the cursor, including everything in it.

## table.merge
Joins the selected cells of one table into one larger cell, combining their text. Select cells in a table first; any merged cells it overlaps are replaced.

## table.split
Undoes a merge: separates the merged cell at the caret back into single cells. It does nothing on a cell that is not merged.

## table.repeatHeader
Marks the first row as a header that repeats at the top of every page the table spans. Choose it again to turn it off.

## table.sort
Reorders the table's rows by the column the caret is in. It offers A to Z or Z to A; numbers sort as numbers, and the header row stays at the top.

## table.toText
Replaces the table with one paragraph per row, the cells of a row separated by tabs. Cell formatting and the grid are dropped.

## table.distributeColumns
Gives every column the same width, sharing the page's text width equally between them. Use it after columns were resized by hand.

## table.selectCell
Selects the cell at the cursor so you can format or clear it as a whole.

## table.selectRow
Selects every cell in the cursor's row.

## table.selectColumn
Selects every cell in the cursor's column.

## table.selectTable
Selects the whole table, ready for formatting, moving or deleting as one piece.

## table.viewGridlines
Shows or hides the faint guide lines between cells in the editor. A view setting only: it is not saved with the file and does not print.

## table.properties
Opens a list of table settings (Cell margins, Row height, Column width, Vertical alignment, Alternative text) and runs the one you choose, which then asks for its value.

## table.altText
Asks for a short title and then a description of the table, stored with it for screen readers and accessibility checks.

## table.style
Offers the built-in table styles in a list, with the current one checked, and applies the one you choose to the table.

## table.look
Offers the style options (such as header row, banded rows and first column) in a list; the one you choose is switched on if it was off and off if it was on.

## table.shading
Offers a list of background colors and fills the selected cells (or the cell at the caret) with the one you choose.

## table.borders
Offers Table borders, No border, Thin black and Thick black and applies the choice to the borders of the selected cells (or the cell at the caret). Table borders returns the cells to the table's own style.

## table.deleteCells
Offers Shift cells left, Delete entire row and Delete entire column for the cell at the caret. Shift cells left moves the rest of the row left and leaves an empty cell at its end, and is refused when a merged cell is in the row. A table keeps at least one row and one column.

## table.splitTable
Cuts the table into two tables above the row the caret is in, leaving an empty paragraph between them. The caret cannot be in the first row.

## table.autofit
Offers AutoFit window (equal columns across the page), Fixed column width (freezes the current widths) and AutoFit contents (widths in proportion to each column's longest text).

## table.rowHeight
Asks for a height in points and sets it on the selected rows, or the row at the caret; 0 lets the row fit its content.

## table.columnWidth
Asks for a width in points and sets the width of the table column the caret is in, leaving the other columns as they are. Use it when one column is too narrow for its content.

## table.distributeRows
Gives every row the height of the tallest row, estimated from its lines of text, so a grid of cells looks even.

## table.cellAlign
Offers Top, Center and Bottom and sets the vertical position of the text in the selected cells (or the cell at the caret). It does not change left or right alignment; use the paragraph alignment commands for that.

## table.cellMargins
Asks for the space in points between the border and the text on every side of the selected cells (or the cell at the caret); leave it empty for the default.

## table.formula
Asks for a formula and inserts its result at the caret as a field. Formulas are SUM, AVERAGE, COUNT, MIN, MAX or PRODUCT of ABOVE, BELOW, LEFT or RIGHT, such as =SUM(ABOVE), or a plain number. The field adds up every number in the cells in that direction, and is recalculated when the cells change.

## tools.customizeKeyboard
Binds a keyboard shortcut to any command. It asks for a shortcut such as Ctrl+Shift+B and a command id; the shortcut alone unbinds it, and reset removes every custom one.

## para.multilevel
Applies a list with several indent levels to the selected paragraphs. It asks for outline (1.1.1), letters (1. a. i.) or bullets.

## para.defineBullet
Creates a bullet list using a character you choose. It asks for the bullet character.

## para.defineNumber
Creates a numbered list in the format you choose. It asks for 1, a, A, i or I.

## para.distribute
Spreads each line of the paragraph evenly between both margins, including the last line, by adjusting the spacing.

## para.shading
Fills the background behind the paragraph with a color. It asks for #rrggbb, or none to clear it.

## para.borders
Draws border lines around the paragraph. It asks for top, bottom, left, right, all or none.

## para.tabs
Sets tab stops on the paragraph. It asks for positions in points such as 72, 144r, 216c, 288d, where a letter sets the alignment and none clears them.

## para.keepLines
Stops a page break from splitting the paragraph, so all its lines stay on one page. Choose it again to turn it off.

## para.widowControl
Avoids leaving a single line of a paragraph alone at the top or bottom of a page. Choose it again to turn it off.

## para.outlineLevel
Assigns the paragraph a place in the document outline. It asks for 1 to 9, or 0 for body text.

## para.rtl
Makes the paragraph read right to left, for scripts such as Arabic and Hebrew.

## para.ltr
Makes the paragraph read left to right, which is the usual direction for Latin text.

## para.promote
Raises the paragraph one level in the outline or list, for example Heading 2 to Heading 1.

## para.demote
Lowers the paragraph one level in the outline or list, for example Heading 1 to Heading 2.

## para.dialog
Sets many paragraph properties at once. It asks for settings such as align=center; before=12; after=6; left=36; spacing=1.5; keepNext; keepLines; widow=off.

## view.outline
Switches to a view that shows only the heading structure so you can reorganize the document, and opens the Outlining tab.

## outline.promoteToHeading1
Turns the current paragraph into a top-level Heading 1.

## outline.promote
Moves the current heading up one level, so Heading 3 becomes Heading 2.

## outline.level
Sets the outline level of the paragraph directly. It asks for 1 to 9, or body for plain text.

## outline.demote
Moves the current heading down one level, so Heading 2 becomes Heading 3.

## outline.demoteToBody
Turns the heading back into ordinary body text, leaving it out of the outline.

## outline.moveUp
Moves the heading under the caret, together with everything beneath it, above the previous heading of the same level. Use it to reorder sections without cutting and pasting.

## outline.moveDown
Moves the heading under the caret and its content below the next heading of the same level. Handy for reordering chapters while looking at the outline.

## outline.expand
Reveals the content that was folded under the heading at the caret. It is available only when the caret is in a heading.

## outline.collapse
Folds the body text under the heading at the caret so only the heading shows. The button stays pressed while the heading is collapsed; run it on an expanded heading to hide its content.

## outline.showLevel
Opens a list of Level 1 to Level 9 and All levels, and shows headings down to the level you pick. Choosing All levels shows everything again.

## outline.showFormatting
Toggles whether the outline shows text with its bold, italic and other character formatting or as plain text. It turns the outline view on if it was not already open.

## outline.firstLineOnly
Toggles showing only the first line of each paragraph in the outline, which makes long bodies easy to scan. It turns the outline view on if needed.

## outline.close
Leaves the outline view and returns to the normal page layout. It is available only while the outline view is open.

## picture.altText
Asks for a text description of the selected picture for screen readers and saves it with the picture. Use it so people who cannot see the image still get its meaning.

## object.altText
Asks for a text description of the selected object, such as a shape or chart, for screen readers. The description is stored with the object.

## picture.size
Asks for a new width in points for the selected picture and scales the height to keep the proportions. The prompt starts with the current width.

## picture.reset
Undoes the size, crop and look changes on the selected picture and returns it to the original image settings. Use it when experiments with a picture went too far.

## arrange.wrap
Lets you choose how text flows around the selected picture: inline, square, top and bottom, behind text or in front of text. Run it again to switch to another setting.

## arrange.position
Places the selected picture at the left, center or right of the page, with the text wrapping around it. It changes only the horizontal alignment.

## arrange.align
In a document it aligns the selected picture to the left, center or right of the page. In a presentation it aligns the selected shape on the slide to an edge or its center (left, center, right, top, middle or bottom).

## arrange.bringForward
Moves the selected picture one step up in the stack of overlapping objects. Use it when a picture is hidden behind another one.

## arrange.sendBackward
Moves the selected picture one step down in the stack of overlapping objects so that others cover it.

## arrange.selectionPane
Asks for the number of an object on the page and selects it. It is the way to reach a picture or shape that is hidden behind another one.

## styles.apply
Opens the list of paragraph styles, such as Heading 1 or Title, and applies the one you pick to every selected paragraph.

## styles.pane
Lists the styles used in the document with how many paragraphs use each. Pick one to apply it to the selection.

## styles.inspector
Shows a summary of the style and formatting of the paragraph at the caret. It only reports; nothing is changed.

## styles.delete
Asks for a style name and removes it from the document. Paragraphs that used the style go back to Normal.

## format.border
Offers none, bottom or box and draws that border around the selected paragraphs. Pick none to remove an existing border.

## picture.crop
Asks for the percent to cut from the left, top, right and bottom of the selected picture, as in 10 0 10 0. The original image is kept, so you can crop again later.

## picture.border
Asks for a color as #rrggbb and a width in points to outline the selected picture. A width alone keeps the current color, and none removes the border.

## picture.transparency
Asks for a percentage from 0 (opaque) to 100 and makes the selected picture that see-through. Use it to place a faded picture behind text.

## picture.corrections
Asks for brightness and contrast as two percentages from -100 to 100, as in 20 10, and applies them to the selected picture.

## picture.color
Switches the selected picture between its original colors and grayscale. Choose it from the list or pass color or grayscale.

## picture.effects
Adds or removes a drop shadow behind the selected picture. Choose shadow or none.

## picture.style
Offers ready-made looks for the selected picture: plain, simple frame, thick black frame, drop shadow, framed with shadow and soft. Picking one replaces the picture's current border and shadow.

## picture.change
Asks for an image file and puts it in place of the selected picture, keeping its position and size settings. Use it to update a picture without redoing the layout.

## picture.compress
Asks for a JPEG quality from 1 to 100 and an optional target resolution in DPI, then shrinks the pictures in the document. It reports the result so you can see how much smaller the file became.

## picture.removeBackground
Asks for a color tolerance from 0 to 255 and makes the picture's background color transparent. A higher tolerance removes more shades close to the background.

## view.altTextPane
Lists the pictures and objects in the document that can carry alt text. Enter an item number and then its description to set it.

## tools.autocorrect
Edits the replacements Office makes while you type. Add typed=replacement, remove with -typed, or turn automatic capitalization on or off.

## insert.shape
Lists shapes such as Rectangle, Oval, Triangle, Diamond and arrows, and inserts the one you pick into the document. Use it for simple diagrams and callouts.

## insert.textBox
Asks for the text and inserts a free-floating text box containing it. Use it for captions or text that should sit apart from the main flow.

## insert.wordArt
Asks for the text and inserts it as decorative WordArt. Restyle it afterwards with WordArt styles, Text fill and Transform.

## shape.fill
screenshot: deck-editor
Fills the selected shape with a colour. From a script or an agent, pass the colour by name.

## shape.outline
Colors and sizes the outline of the selected shape. In a document it asks for a color as #rrggbb and a width in points, or none; in a presentation it offers a color palette.

## shape.effects
Adds or removes a drop shadow on the selected shape. Choose shadow or none.

## shape.alignText
Sets where the text sits inside the selected shape: top, middle or bottom.

## wordArt.style
Applies a preset look to the selected WordArt, such as Fill black, Fill blue, Fill orange, an outline, Outline only or Fill gold with outline.

## wordArt.textFill
Asks for a color as #rrggbb and fills the letters of the selected WordArt with it.

## wordArt.textOutline
Asks for a color as #rrggbb to outline the letters of the selected WordArt, or none to remove the outline.

## shape.link
Makes the selected shape clickable. Enter a web address or a #bookmark in the document; leave it empty to remove the link.

## wordArt.transform
Bends the selected WordArt into a shape: none, arch up, arch down, wave or slant up.

## view.newWindow
Opens the same document in another window so you can look at two places at once. Edits in either window show in both.

## view.vertical
Shows the pages stacked top to bottom and scrolls vertically. It is the usual way to read a document.

## view.sideToSide
Lays the pages out next to each other in a row that scrolls horizontally, like the spread of a book.

## view.multiplePages
Asks how many pages to show per row and tiles that many pages across the window. Use it to judge the overall layout.

## view.marks
Shows or hides formatting marks such as paragraph ends, spaces and tabs. It helps find stray spaces and empty paragraphs.

## view.ruler
Shows or hides the ruler above the page, which displays the margins and tab positions in inches.

## view.split
Splits the window into two panes showing the same document, so you can edit one place while reading another. Run it again to remove the split.

## view.focus
Hides the toolbar and other chrome so only the page remains. Run it again to bring them back.

## view.immersive
Switches to a reading view with large text and few distractions. Run it again to return to normal editing.

## file.new
Asks whether to create a document, spreadsheet, presentation or drawing and opens a new empty file of that kind. The current file is not changed.

## file.open
Opens the file browser to pick an existing file from your account and loads it for editing.

## file.save
Saves the file under its current name and location. Office also saves changes as you work, so this is mainly for peace of mind.

## file.saveAs
Asks for a title and saves a copy of the file under it, leaving the original untouched. Use it to branch a version of the file.

## file.exportDocx
Saves a copy of the document as a Microsoft Word .docx file. Word cannot hold every feature of this editor, so some formatting may be simplified. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportPdf
Saves the document, spreadsheet or presentation as a PDF laid out like the pages you see (a spreadsheet is printed from its sheets). A server's export watermark, if one is set, is stamped on document pages. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportOdt
Saves a copy of the document as an OpenDocument text (.odt) file, which LibreOffice and other open-source suites open. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportRtf
Saves a copy of the document as Rich Text Format (.rtf). Complex layout may be simplified. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportMd
Saves a copy of the document as Markdown. Before anything is written, a window lists what Markdown cannot hold (each place is listed by kind and selects it on the page), and Simplify the document removes exactly those things as one undoable step. Headings, lists, tables and emphasis are kept as text markup. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportAdoc
Saves a copy of the document as AsciiDoc. Before anything is written, a window lists what AsciiDoc cannot hold, and Simplify the document removes exactly those things as one undoable step. Headings, lists and emphasis are kept. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportTex
Saves a copy of the document as LaTeX source. Before anything is written, a window lists what LaTeX output cannot hold, and Simplify the document removes exactly those things as one undoable step. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportHtml
Saves a copy of the document as a web page (.html). It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportTxt
Saves only the text of the document as a .txt file, with formatting and pictures left out. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportPng
For a document, draws every page at 1920 pixels wide and saves them together as one .zip file of PNG images named Page1.png, Page2.png and so on; for a drawing it saves the picture as one PNG. Use it for pictures rather than an editable file. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.print
Sends the file to the printer through the system print dialog. It is disabled when your organization does not allow printing.

## file.encrypt
Offers to set a password or remove the existing one. A file saved under a password cannot be opened without it, so keep the password safe.

## file.share
Opens the sharing dialog where you choose who can view or edit the file and create links to it.

## file.startApproval
Sends the open file through an approval workflow, asking the chosen people to approve or reject it. It reports an error if the file cannot be submitted yet.

## file.approvals
Opens your approvals inbox listing files waiting for you to approve or reject, with their status.

## file.submissions
Opens the Submissions screen. Every submission you send to the Office server is recorded there: the file, the assignment target, your group, the time, the document version and the file's size and fingerprint, and whether delivery succeeded. You see your own. A lead of a group also sees the group's submissions, but only while the server's privacy settings let staff view submissions; students never see anyone else's. A Restricted document is listed without its file name, and each time a lead views a group's submissions the server writes it to the audit log.

## file.apiKeys
Opens the account page for creating and revoking API keys, which scripts and integrations use to act on your files.

## file.label
Opens a list of sensitivity labels such as public, internal or confidential and applies your pick to the open file. Labels can restrict how the file is shared.

## file.audit
Opens the audit log of who did what on the server. Only administrators can use it.

## file.serverSettings
Opens the administration settings of the Office server. Only administrators can use it.

## file.administration
Opens Administration: the server's health, storage per person, and the accounts an administrator can search, disable or promote, followed by groups, settings, audit and API keys. You need to be signed in to a Quantum Office server; the dashboards appear only for administrators.

## file.privacyMode
Turns privacy mode on or off for the open file. In privacy mode the file opens only after the device confirms it is you with a fingerprint or a face, every time and on every device; a device with neither set up cannot open it. Turning it off asks for the same confirmation.

## file.signOut
Signs you out of the Quantum Office server on this device. Your files stay on the server, and signing in again opens them. You need to be signed in.

## file.deleteAccount
Deletes your account on the Quantum Office server for good, after you type its address and give its password. Every file you own there is deleted, also for the people you shared it with, along with your keys and memberships. Files on this device and in your own cloud drive stay. You need to be signed in.

## file.submit
Submits the open file for approval or review in the workflow it belongs to. It tells you when the file is not part of a workflow.

## file.close
Closes the open file and returns you to the file list. Changes are saved first, so nothing you typed is lost.

## tools.search
screenshot: doc-editor
Opens the command search. Type part of a command name and pick it from the list to run it.

## tools.macros
Opens the script editor where you write, run and manage the scripts saved with the file. Scripts can drive any command by its id.

## tools.recordMacro
Starts recording the commands you run. Run it again to stop, and the recording opens in the script editor to be named, saved with the file and replayed.

## view.darkMode
Switches the whole application between the light and dark appearance. The choice is remembered.

## cell.currency
Formats the selected cells as currency with a dollar sign, thousands separators and two decimals. The underlying values are not changed.

## cell.percent
Formats the selected cells as percentages with two decimals, so 0.25 shows as 25.00%.

## cell.number
Formats the selected cells as numbers with thousands separators and two decimals.

## cell.format
Opens a list of number formats (Automatic, Number, Percent, Currency, Date, Plain text) and applies the one you pick to the selected cells.

## cell.format.0
Returns the selected cells to automatic formatting, where Office picks a display based on what you typed.

## cell.format.1
Shows the selected cells as numbers with thousands separators and two decimals.

## cell.format.2
Shows the selected cells as percentages, so 0.5 appears as 50.00%.

## cell.format.3
Shows the selected cells as currency with a dollar sign and two decimals.

## cell.format.4
Shows the selected cells as dates. Use it for cells holding date values.

## cell.format.5
Treats the selected cells as text, so entries such as 007 are shown exactly as typed.

## cell.autoSum
Writes a SUM formula into the selected cell that adds the unbroken run of numbers directly above it, up to the first blank or text cell. It tells you so when there are no numbers above, and does nothing in the first row.

## cell.bold
Makes the selected cells bold, or removes bold when all of them already are; with a mix, every cell becomes bold. The button stays pressed while the selection is bold. One undo step.

## cell.italic
Slants the text of every selected cell, or straightens it again when all of them already are. Use it to set notes or labels apart from the data.

## cell.underline
Draws a line under the text of every selected cell, or removes it when all of them already have one. Often used for headings or totals.

## cell.strike
Draws a line through the text of the selected cells, or removes it when all of them already have one. Useful for finished items.

## cell.wrap
Lets long text in the selected cells continue on extra lines instead of running past the cell edge, or turns that off when all of them already wrap.

## cell.color
Sets the text color of the selected cells, picked from a palette (the first entry restores the default) or given as a color name or #rrggbb. One undo step.

## cell.fill
Sets the background color of the selected cells, picked from a palette (the first entry clears the fill) or given as a color name or #rrggbb.

## cell.font
Sets the typeface of the selected cells from a list, or by a name such as Arial.

## cell.size
Sets the font size of the selected cells from a list (Default, then 8 to 36), or as a number of points from 1 to 409 given to a macro or assistant. Default restores the workbook's own size.

## cell.borders
Draws borders on the selected block. All gives every cell a border on all four sides; Outside draws only around the whole block and clears the cells' own borders inside it; Bottom adds a line under the last selected row and keeps every other border; None removes all borders in the block.

## cell.rotate
Turns the text in the selected cells by a preset (level, angle up or down, rotate up or down, vertical stack) or, from a macro or assistant, by any angle from -90 to 90 degrees. Handy for narrow column headings.

## cell.conditional
Adds a rule over the selected cells that paints matching cells with a light red fill and dark red text (a color scale paints red to green by value). The menu offers Top 10, Bottom 10, Color scale, Text contains, Less than and Greater than, the last three asking for a value; Clear rules removes the rules that touch the selection. A macro or an assistant can also give between A B, equal N and any count for top or bottom.

## cell.alignLeft
Aligns the contents of the selected cells to the left edge.

## cell.alignCenter
Centers the contents of the selected cells horizontally.

## cell.alignRight
Aligns the contents of the selected cells to the right edge, the usual choice for numbers.

## cell.alignTop
Places the contents of the selected cells at the top of each cell.

## cell.alignMiddle
Centers the contents of the selected cells vertically.

## cell.alignBottom
Places the contents of the selected cells at the bottom of each cell.

## cell.validation
Restricts what can be typed into the selected cells: a list of choices (typed, or a range such as $F$1:$F$9), or whole numbers, decimals or text lengths between a least and a most. A new rule replaces any rule that overlaps the selection, and Clear removes the rules there.

## cell.pickFromList
For a cell that has a list validation, asks you to choose one of its allowed values and enters it in the selected cell. It is disabled when the cell has no list of choices.

## data.sortAsc
Sorts the sheet's data rows by the selected cell's column, A to Z or smallest to largest. Rows above the frozen line stay where they are, and so does a header row of column names, frozen or not; on a plain sheet with nothing frozen the first row sorts too. Whole rows move together.

## data.sortDesc
Sorts the sheet's data rows by the selected cell's column, Z to A or largest to smallest. Rows above the frozen line stay where they are, and so does a header row of column names, frozen or not; on a plain sheet with nothing frozen the first row sorts too.

## data.sortRange
Sorts only the rows you selected, by the selected cell's column from A to Z, leaving the rest of the sheet in place. Select at least two rows that are next to each other first, by dragging or shift-clicking; otherwise it explains what to do. It ignores frozen rows.

## data.filter
Hides every row whose value in the selected cell's column differs from the selected cell's value, an exact match. Rows above the frozen line and empty rows below the data stay visible. Show all rows removes it; it is a view, not an edit, so Undo does not.

## data.clearFilter
Removes the active filter and shows every row again. It is available only while a filter is on.

## data.removeDuplicates
Deletes rows that repeat an earlier row in every cell of the sheet, keeping the first of each, below the frozen rows. Empty rows are left alone, and the number 1 and the text "1" count as different. It tells you how many rows went, and one Undo restores them all.

## data.splitText
Splits text in the selected column into the columns to its right at a separator: comma, semicolon, space, tab or one character you type, with a preview of each. With a single cell selected it splits the whole column below the frozen rows. Formula cells are skipped, filled cells to the right are overwritten, and one Undo reverts it.

## cell.merge
Joins the selected block into one larger cell, first taking apart any merge it overlaps. It is disabled unless more than one cell is selected, and one Undo reverts it.

## cell.unmerge
Splits a merged cell back into separate cells. It is available only when the selected cell is merged.

## edit.clear
Empties the selected cells but keeps their formatting.

## edit.clearFormat
Removes the formatting of the selected cells but keeps their values.

## edit.fillDown
Copies the top cell of the selection into the cells below it. Select the cell to copy together with the cells to fill.

## edit.fillRight
Copies the leftmost cell of the selection into the cells to its right. Select the cell to copy together with the cells to fill.

## column.addNamed
Asks for a name and writes it as a new column heading in the first empty cell to the right in the header row, which is the top of the selected column's run of filled cells. It does nothing for an empty name.

## insert.photoTable
Takes a photo of a printed table with the camera, reads the text and puts it into cells as a table.

## insert.receipt
Takes a photo of a receipt, reads the lines and adds them as an expense row. It relies on the camera and text recognition.

## edit.goTo
Asks for a cell reference such as B7 and moves the selection there.

## view.formulas
Shows the formulas in the cells instead of their results. Run it again to see values.

## cell.decimalMore
Shows one more decimal place, based on the number format of the selected block's first cell and applied to all of it. A cell with automatic format becomes 0.0.

## cell.decimalLess
Shows one fewer decimal place, based on the number format of the selected block's first cell and applied to all of it. A format with no decimals is left as it is.

## cell.date
Formats the selected cells as dates written year-month-day, such as 2026-12-06. The values are not changed.

## cell.time
Formats the selected cells as times of day written hours:minutes, such as 14:30. The values are not changed.

## cell.text
Formats the selected cells as plain text so entries are kept exactly as typed.

## column.width
Asks for a width in characters, from 1 to 255 and prefilled with the current one, and gives it to every selected column. Use it when text is cut off or a column wastes space.

## cell.comment
Asks for a note, prefilled with the cell's current one, and attaches it to the first selected cell. Leaving it empty removes an existing comment.

## cell.link
Asks for a web address or a #Sheet!A1 reference and turns the first selected cell into a link. An address with no scheme gets https:// in front; a reference to a sheet the workbook lacks is refused. Leaving it empty removes the link.

## row.height
Asks for a height in points, from 0 to 409, and gives it to every selected row; 0 puts back the default. Use it to make room for larger text or wrapped lines.

## column.autoFit
Resizes each selected column to its longest entry as displayed, plus a small margin, within 4 to 100 characters. It reads every used row of the sheet, not only the selected ones.

## data.namedRanges
Asks for a name such as Totals and gives it to the selected cells, so formulas can refer to the range by name. A name starts with a letter or underscore, uses only letters, digits, underscores and dots, and cannot look like a cell such as B7.

## edit.pasteValues
Pastes copied cells as plain values only, dropping their formulas and formatting.

## edit.selectAll
Selects every cell on the sheet so a following command applies to all of them.

## chart.insert
Asks for a kind (Column, Bar, Line, Pie or Scatter) and then inserts that chart. With a chart selected it turns that chart into the kind; otherwise it charts the block of filled cells around the selected cell, or the selected rows. It needs a selected cell.

## chart.column
Inserts a column chart of the block of filled cells around the selected cell (or of the selected rows), drawn as vertical bars and placed beside the data, or under it when there is no room. When a chart is already selected it turns that chart into this kind instead. Selecting empty cells shows a message and inserts nothing.

## chart.bar
Inserts a bar chart of the block of filled cells around the selected cell (or of the selected rows), drawn as horizontal bars and placed beside the data, or under it when there is no room. When a chart is already selected it turns that chart into this kind instead. Selecting empty cells shows a message and inserts nothing.

## chart.line
Inserts a line chart of the block of filled cells around the selected cell (or of the selected rows), drawn as lines, good for trends and placed beside the data, or under it when there is no room. When a chart is already selected it turns that chart into this kind instead. Selecting empty cells shows a message and inserts nothing.

## chart.pie
Inserts a pie chart of the block of filled cells around the selected cell (or of the selected rows), drawn as slices, each a share of the total and placed beside the data, or under it when there is no room. When a chart is already selected it turns that chart into this kind instead. Selecting empty cells shows a message and inserts nothing.

## chart.scatter
Inserts a scatter chart of the block of filled cells around the selected cell (or of the selected rows), drawn as points and placed beside the data, or under it when there is no room. When a chart is already selected it turns that chart into this kind instead. Selecting empty cells shows a message and inserts nothing.

## chart.edit
Opens a menu for the selected chart: Title (asks for the heading), Bigger, Smaller, Move right, Move down, Remove chart, the three groupings (Side by side, Stacked, Stacked to 100%), the four trendlines (none, linear, exponential, moving average), Show or Hide values, and Show or Hide legend. Tap a chart first; it is unavailable otherwise. The chart's data range is the block it was made from and is not changed here.

## sheet.new
Adds an empty sheet after the last one, named Sheet followed by the first number the workbook does not use yet (Sheet2, Sheet3 and so on), and switches to it. Use separate sheets to keep related tables in one file.

## sheet.rename
Asks for a name, prefilled with the current one, and gives it to the current sheet; the new name shows on its tab and is what formulas on other sheets refer to. An empty name or one another sheet already has is refused with a message saying why. A macro or an assistant passes the name directly.

## sheet.duplicate
Makes a copy of the current sheet right after it, named after the original with a number in brackets, such as Budget (2), and switches to the copy. The copy keeps the cells as typed (so its formulas read its own cells), their formatting, column widths and row heights, merged cells, charts, frozen panes, validation and conditional formatting rules, hidden rows and columns, the tab color and protection. Undo removes the copy in one step.

## sheet.move
Moves the current sheet one position to the right among the sheet tabs. It is disabled on the last sheet.

## sheet.moveLeft
Moves the current sheet one position to the left among the sheet tabs. It is disabled on the first sheet.

## cell.insertFunction
Lists the functions the spreadsheet supports, the common ones (SUM, AVERAGE, COUNT, IF, VLOOKUP and the like) first, and starts the chosen one in the formula bar as =NAME(, ready for you to type its arguments and press Enter. When the formula bar already holds a formula the function is added at its end instead. A macro or an assistant passes the function's name; a name the spreadsheet does not know is refused.

## sheet.color
Shows a list of colors and colors the current sheet's tab with the one you pick, or clears it with None. A macro or an assistant passes a color name such as Red, a hex value such as #2E7D32, or None.

## sheet.protect
Locks the current sheet's cells against editing, while its formulas keep calculating. The button stays pressed while the sheet is protected; running it again unprotects the sheet. Protection is saved with the workbook.

## sheet.delete
Asks you to confirm, then removes the current sheet from the workbook and shows the sheet that took its place. Deleting a sheet cannot be undone, and it also clears the undo history of earlier edits. It is disabled when only one sheet is left.

## data.pivot
Creates a new sheet, Pivot1, Pivot2 and so on, summarizing the selected block, or all used cells when no block is selected; the first row must hold the field names. You pick the rows field, an optional columns field, the values field and Sum, Count, Average, Max or Min, or say rows FIELD, columns FIELD and values FIELD with the function. The result is live formulas with grand totals, so it follows changes to the values but not new row or column keys. It lists at most 500 row keys and 50 column keys.

## row.hide
Hides the selected rows without deleting them, and moves the selection to the nearest visible cell. One Undo shows them again.

## row.unhide
Shows hidden rows again. When the selection spans hidden rows only those are shown; otherwise every hidden row of the sheet is shown. It is disabled while no row is hidden.

## column.hide
Hides the selected columns without deleting them, and moves the selection to the nearest visible cell. One Undo shows them again.

## column.unhide
Shows hidden columns again. When the selection spans hidden columns only those are shown; otherwise every hidden column of the sheet is shown. It is disabled while no column is hidden.

## row.insertAbove
Inserts one empty row above the selected cell's row and shifts the rows below down. Formulas that point at moved cells follow them. Undoable.

## row.insertBelow
Inserts one empty row below the selected cell's row and shifts the rows beneath it down. Formulas that point at moved cells follow them. Undoable.

## row.delete
Deletes the selected cell's row and shifts the rows below up. A formula that referred to a cell in it shows #REF!, and a range that included the row shrinks. Undo brings the row back.

## column.insertLeft
Inserts one empty column to the left of the selected cell's column and shifts the columns right. Formulas that point at moved cells follow them. Undoable.

## column.insertRight
Inserts one empty column to the right of the selected cell's column and moves the columns after it over by one. Formulas that point at moved cells follow them. Undoable.

## column.delete
Deletes the selected cell's column and shifts the columns to its right left. A formula that referred to a cell in it shows #REF!. Undo brings the column back.

## view.freezeColumns
Keeps the columns to the left of the selected cell in view while you scroll sideways. Use Unfreeze panes to release them.

## view.freezeRows
Keeps the rows above the selected cell in view while you scroll down, which is how a header row stays visible.

## view.unfreeze
Releases frozen rows and columns so the whole sheet scrolls together. It is available only when something is frozen.

## insert.image
Asks for a file path or storage name and places the picture in the document or on the sheet.

## insert.part.DOCUMENT
Embeds a live document in this file. Edits in the original show up here.

## insert.part.DECK
Embeds a live presentation in this file. Edits in the original show up here.

## insert.part.DRAWING
Embeds a live drawing in this file. Edits in the original show up here.

## file.exportXlsx
Saves a copy of the workbook, every sheet, as a Microsoft Excel .xlsx file. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportOds
Saves a copy of the workbook as an OpenDocument spreadsheet (.ods) that LibreOffice and others open. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportCsv
Saves the first sheet only as comma-separated text, each cell as the text it shows. Formatting, formulas, charts and other sheets are not included. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## slide.new
screenshot: deck-editor
Adds an empty white slide after the current one and shows it. It does not copy the current slide's layout or placeholders; use Layout to add those. Undo removes it.

## slide.duplicate
Makes a copy of the current slide right after it and shows the copy. The copy keeps the slide's shapes, animations, notes, background and transition, and its shapes get ids of their own. Undo removes it.

## slide.delete
Removes the current slide, with everything on it, without asking. It is disabled when only one slide is left, because a presentation keeps at least one. Undo brings it back.

## insert.rect
screenshot: deck-editor
Draws a rectangle in the middle of the slide and selects it, ready to move, resize or fill.

## insert.ellipse
Draws an ellipse in the middle of the slide and selects it, ready to move, resize or fill.

## insert.triangle
Draws a triangle in the middle of the slide and selects it, ready to move, resize or fill.

## arrange.front
Moves the selected shape in front of every other object on the slide.

## arrange.back
Moves the selected shape behind every other object on the slide.

## slide.present
Starts the slide show at the slide you are editing, full screen. Escape returns to the editor. Hidden slides are skipped.

## slide.moveUp
Moves the current slide one position earlier in the deck.

## slide.moveDown
Moves the current slide one position later in the deck.

## slide.moveTo
Asks for a slide number and the position to put it at, such as 4 3, or 4 end to send slide 4 to the end of the deck. Both are counted from 1; a number outside the deck is refused with a message. The moved slide becomes the current one.

## layout.newFromSlide
Asks for a name and makes a slide layout (Keynote's master slide) from the current slide: its background, its placeholders (title, body, slide number, object and media) and its other elements, which become artwork shown behind every slide that uses the layout. The current slide then uses the new layout. Layouts are saved in the deck and in PowerPoint files.

## layout.apply
Asks for a layout's name and gives it to the current slide: the slide takes the layout's background and artwork, and its title, body and other placeholders move to where the layout puts them. Your text stays.

## layout.updateFromSlide
Makes the current slide's layout look like the slide: its background and the place of each placeholder. Every other slide on that layout follows, except for a placeholder you moved on that slide yourself.

## layout.rename
Asks for a new name for the current slide's layout; the slides that use it keep using it.

## layout.duplicate
Copies the current slide's layout under a new name, to change the copy without touching the slides on the original.

## layout.delete
Deletes the current slide's layout. The slides that used it keep everything they have and no longer follow any layout.

## slide.hide
Toggles hiding the current slide; the button stays pressed while it is hidden. A hidden slide stays in the deck but is skipped during the slide show.

## slide.presentFromStart
Starts the slide show from the first slide, whichever slide you are editing.

## slide.background
Asks for a color from the palette, or a name or #rrggbb in a macro or assistant, and fills the current slide's background with it. Only the current slide changes; Apply to all slides copies it to the others.

## slide.transition
Sets how the show moves onto the current slide: none, fade, dissolve, push, cover, uncover, wipe, zoom, cube, flip, page-flip, doorway, swap, swing, twist, scale, iris, clothesline, confetti, drop, grid, shimmer, sparkle, mosaic, object-push, object-zoom or object-cube, each lasting half a second. None puts back the default. It applies to this slide only.

## slide.notes
Asks for the speaker notes of the current slide, prefilled with the existing ones, and replaces them with what you type; a new line starts a new paragraph, and empty text clears them. Notes are not visible to the audience.

## edit.duplicate
Makes a copy of the selected element on the slide, offset slightly from the original.

## edit.delete
Removes the selected element from the slide.

## insert.line
Draws a straight line on the slide and selects it, ready to move or resize.

## insert.arrow
Draws a line with an arrowhead on the slide and selects it, ready to move or resize.

## shape.opacity
Asks for a percentage such as 50 and makes the selected shape that opaque, so shapes beneath show through.

## shape.rotate
Rotates the selected shape. Choosing the command turns it 90 degrees to the right, and a degrees value such as 45 sets an exact angle.

## shape.flip
Mirrors the selected shape from left to right.

## shape.shadow
Adds a soft drop shadow behind the selected shape, or removes it when the shape already has one. It lifts the shape visually off the page.

## shape.crop
Asks for the percent to cut from each side of the selected picture, as left top right bottom or one number for all sides.

## arrange.forward
Moves the selected shape one step toward the front among overlapping objects.

## arrange.backward
Moves the selected shape one step toward the back among overlapping objects.

## arrange.distribute
Spaces three or more selected shapes evenly, horizontally or vertically. It is disabled with fewer than three shapes selected.

## arrange.ungroup
Splits the selected group back into its separate shapes. It is available only when a group is selected.

## arrange.lock
Locks the selected shape so it cannot be moved or resized by accident. Run it again to unlock.

## format.alignLeft
Lines up the selected paragraphs against the left margin with a ragged right edge, the usual setting for body text.

## format.alignCenter
Centers each line of the selected paragraphs between the margins. Typical for titles, headings and short captions.

## format.alignRight
Lines up the selected paragraphs against the right margin, leaving the left edge ragged. Useful for dates, signatures and numbers.

## format.bullets
Turns the selected paragraphs into a bulleted list, or back into plain paragraphs.

## format.numbering
Turns the selected paragraphs into a numbered list, or back into plain paragraphs.

## format.lineSpacing
Asks for a multiple of a line, such as 1.5, and sets the spacing between the lines of the selected paragraphs.

## animate.add
Gives the selected shape an entrance animation: appear, fade, fly, zoom or wipe, half a second long, started on click. A shape has one entrance, so choosing again replaces it in the same place in the sequence. It is disabled until a shape is selected.

## animate.remove
Removes the selected shape's animation so it simply appears with its slide. It is disabled when the shape has none.

## animate.order
Moves the selected shape's animation one place earlier in the slide's sequence, so it plays before the one that was ahead of it. It is disabled when the shape has no animation or already animates first.

## slide.size
Switches the whole deck between widescreen (16:9, 960 by 540) and standard (4:3, 720 by 540). Every shape keeps its place and size relative to the slide, so shapes stretch or squeeze with it. It does nothing when the deck already has that size, and is one undo step.

## view.notes
Shows or hides the speaker notes area under the slide.

## view.grid
Shows or hides a grid on the slide to help position shapes.

## view.sorter
Switches between the slide editor and an overview of slide thumbnails where you can reorder slides.

## view.guides
Shows or hides smart guides that snap and align shapes to others while you drag them.

## insert.video
Asks for a file path or storage name of an mp4, mov or mp3 file and adds it to the slide.

## slide.layout
Opens a list of layouts such as Title and Content and applies the one you pick to the current slide. Existing placeholders of the same role are moved and resized into the layout's boxes, missing ones are added as empty text boxes, and your other shapes stay as they are.

## slide.master
Copies the current slide's background and transition to every other slide, as one undo step. Nothing else is copied. It is disabled when the deck has only one slide.

## insert.part.SHEET
Embeds a live spreadsheet in this file. Edits in the original show up here.

## file.exportPptx
Saves a copy of the presentation as a Microsoft PowerPoint .pptx file. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportOdp
Saves a copy of the presentation as an OpenDocument (.odp) file for LibreOffice and other OpenDocument apps. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportImages
Draws every slide at 1920 pixels wide and saves them together as one .zip file of PNG images named Slide1.png, Slide2.png and so on. It asks where to save the file. A copy of a password-protected file is encrypted with the same password; formats that cannot be encrypted refuse it, so the copy is never left readable. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.


## file.groups
Groups, in the File tab. Lists the classes, departments and teams you belong to on the signed-in server (every group, for an administrator), indented under the group they sit in, with each group's kind, your role in it, and whether it is archived. Choose a group to see its members, each with their role and where the membership came from: an administrator, a CSV roster, an invite code, an approved request, an LTI course, your identity provider or SCIM. A group lead or an administrator can also add a member as a member or a lead, remove one, create an invite code (optionally one that waits for approval), approve or deny join requests, and import a CSV roster. An import always shows what it would add and change first and only applies once you confirm.

## file.joinGroup
Join a group, in the File tab. Asks for the invite code a teacher or group lead gave you. You join at once, or, when the code needs approval, your request waits until a lead approves it.

## file.exportSvg
screenshot: drawing-editor
Saves the drawing as a Scalable Vector Graphics (.svg) file that web browsers, Inkscape and Illustrator open. Shapes, paths, text and groups stay as vectors, so the picture stays sharp at any size. It asks where to save the file. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## file.exportPsd
screenshot: drawing-editor
Saves the drawing as a layered Adobe Photoshop (.psd) file. Each object becomes a Photoshop layer and each group a layer group, with names, visibility, opacity and blend modes kept, so the file can be retouched in Photoshop or Photopea. Vector shapes become pixels in the file. It asks where to save the file. It is refused when your organization does not allow exporting, and a server may ask you to confirm first. Each export is recorded in the version history.

## art.select
screenshot: drawing-editor
Makes a click pick the topmost visible, unlocked object under the pointer, and dragging moves what is picked. Commands such as Delete, Group or Align act on what this tool picked; Select all picks everything at once.

## art.pan
screenshot: drawing-editor
Lets dragging slide the whole canvas instead of editing it, which is handy once you have zoomed in past the window's edges. Nothing in the drawing changes while this tool is active.

## art.rectangle
screenshot: drawing-editor
Drag on the canvas to draw a box from one corner to the opposite one. The new shape is filled with the current fill colour, named Rectangle in the layers panel, and placed above whatever is selected, inside the selected group if there is one.

## art.ellipse
screenshot: drawing-editor
Drag on the canvas to draw an oval that fits the box you drag out; drag a square box for a circle. It is filled with the current fill colour, like the rectangle.

## art.line
screenshot: drawing-editor
Drag from where the segment should start to where it should end. A straight line has no inside, so it is drawn with the current stroke colour and width rather than the fill.

## art.pen
screenshot: drawing-editor
Builds a path one point at a time: each click adds the next point, and every point is its own undo step. Switching to another tool finishes the path; a single click with no second point leaves nothing behind.

## art.freehand
screenshot: drawing-editor
Follows the pointer as you drag and turns the trail into a smoothed vector path, drawn with round ends in the current stroke colour and width, so it can still be selected, recoloured and moved afterwards.

## art.brush
screenshot: drawing-editor
Paints pixels wherever you drag, onto the selected paint layer or, when none is selected, onto a new paint layer the size of the drawing. Unlike Freehand, the result is a bitmap: it suits shading and texture.

## art.eraser
screenshot: drawing-editor
Rubs out the pixels of the selected paint layer where you drag, letting what is beneath show through. Vector shapes are not cut; select and delete them, or hide them, instead.

## art.text
screenshot: drawing-editor
Click where words should go to place a text layer there, 24 points high in the current fill colour; change its words in the property inspector. The Select tool moves it later and Fill colour recolours it.

## art.eyedropper
screenshot: drawing-editor
Click any spot of the drawing to make the colour under the pointer the current fill colour, ready for the next shape or for Fill colour on the selection.

## art.fill
screenshot: drawing-editor
Click a shape to give it the current fill colour, replacing its old fill. On a paint layer it floods the connected area of similar colour around the click instead, like a paint bucket in a bitmap editor.

## art.insertImage
screenshot: drawing-editor
Asks for a PNG, JPEG or GIF file and places it in the drawing as a new picture layer, centred on the page and scaled down to fit when it is larger than the page. The picture arrives selected, so you can drag it into place or pull a corner handle to resize it straight away, and Undo removes it in one step. It is saved with the drawing and appears in SVG, PNG and PSD exports. A macro or an assistant passes the picture's file path or storage name instead of using the file picker.

## art.delete
screenshot: drawing-editor
Removes every selected object, groups with everything inside them, from the drawing. Undo brings them back in the same place and stacking order.

## art.duplicate
screenshot: drawing-editor
Places a copy of each selected object just above its original and nudged ten units down and right, so the copy is visible, and selects the copies so you can drag them straight away. Undo removes all the copies in one step.

## art.selectAll
screenshot: drawing-editor
Picks every object at the top level of the drawing, so the next command (move, align, group, delete) applies to the whole picture. Objects inside groups come along with their group.

## art.deselect
screenshot: drawing-editor
Clears the selection so nothing is picked; new shapes then go on the top level of the drawing instead of into a selected group.

## art.fillColor
screenshot: drawing-editor
Sets the colour new shapes are filled with and recolours the inside of every selected shape, or the letters of selected text. Choose None to leave a shape hollow so only its outline shows. A macro or an assistant can pass a colour name or a #rrggbb value.

## art.strokeColor
screenshot: drawing-editor
Sets the colour of the outline drawn around new shapes and lines, and gives every selected shape that outline colour, adding a thin outline to a shape that had none. None removes the outline from the selection.

## art.strokeWidth
screenshot: drawing-editor
Sets how thick outlines and lines are, in points, for new shapes and for every selected shape. A shape with no outline gets one in the current stroke colour at the chosen width.

## art.opacity
screenshot: drawing-editor
Makes the selected objects see-through by the chosen amount, letting what is beneath show; 100% is solid and lower values are fainter. Groups fade as a whole. Photoshop exports keep the value on each layer.

## art.front
screenshot: drawing-editor
Moves each selected object above all of its siblings, so nothing in the same group or level covers it. The layers panel shows the new order.

## art.forward
screenshot: drawing-editor
Moves each selected object one step up past the sibling directly above it, for fine control over which shape covers which.

## art.backward
screenshot: drawing-editor
Moves each selected object one step down behind the sibling directly beneath it.

## art.back
screenshot: drawing-editor
Moves each selected object beneath all of its siblings, behind everything else in the same group or level, which is the usual place for a background shape.

## art.group
screenshot: drawing-editor
Puts the selected objects into one new group that moves, scales, fades and stacks as a unit, and selects that group. Each object keeps where it appears on the canvas.

## art.ungroup
screenshot: drawing-editor
Breaks the selected group apart, putting its members back where the group was and selecting them. The group's position and opacity are folded into each member, so nothing moves or changes shade.

## art.alignLeft
screenshot: drawing-editor
Slides the selected objects sideways until their left edges sit on the leftmost edge among them. Vertical positions are untouched; the whole change is one undo step.

## art.alignCenter
screenshot: drawing-editor
Slides the selected objects sideways so their horizontal centres line up on the middle of the box surrounding all of them, stacking them in a neat column.

## art.alignRight
screenshot: drawing-editor
Slides the selected objects sideways until their right edges meet the rightmost edge among them.

## art.alignTop
screenshot: drawing-editor
Moves the selected objects up or down until their top edges sit on the highest top among them, leaving horizontal positions as they were.

## art.alignMiddle
screenshot: drawing-editor
Moves the selected objects up or down so their vertical centres line up on the middle of the box surrounding them, putting them in one tidy row.

## art.alignBottom
screenshot: drawing-editor
Moves the selected objects up or down until their bottom edges rest on the lowest bottom among them, as if standing on one baseline.

## art.distributeHorizontally
screenshot: drawing-editor
Keeps the leftmost and rightmost of three or more selected objects where they are and moves the ones between so the gaps from one object to the next are equal.

## art.distributeVertically
screenshot: drawing-editor
Keeps the top and bottom objects of three or more selected ones in place and spaces the others between them with equal gaps.

## art.hide
screenshot: drawing-editor
Turns the selected objects invisible without deleting them; run it again to show them. A hidden object cannot be picked on the canvas, and stays a hidden layer in a Photoshop export.

## art.lock
screenshot: drawing-editor
Protects the selected objects from being picked or dragged on the canvas, so you can work on top of a background without nudging it. Run it again, or untick Locked in the inspector, to unlock.

## art.rename
screenshot: drawing-editor
Gives the selected object a name of your choosing; the name shows in the layers panel and becomes the layer name in a Photoshop export, which makes large drawings easier to find your way around.

## art.panels
screenshot: drawing-editor
Shows or hides the side column with the layer list and the property inspector, giving the canvas the whole width when you only need to draw.

## art.zoomIn
screenshot: drawing-editor
Magnifies the canvas by a quarter each time for detailed work. Only the view changes; the drawing and its exports keep their size.

## art.zoomOut
screenshot: drawing-editor
Shrinks the view of the canvas by a fifth each time to see more of a large drawing at once.

## art.zoom
screenshot: drawing-editor
Picks an exact magnification for the canvas, from half size to four times; a macro can pass any percentage, such as 150.

## art.fit
screenshot: drawing-editor
Scales and centres the view so the whole drawing fits in the window, a quick way back after zooming or panning far away.

## references.customToc
Inserts a table of contents at the caret as a real TOC field. It asks for the heading levels (such as 1-3) and for how page numbers appear: right aligned with dot leaders, after the entry, or none. When the document already has a table of contents, it updates that one instead and the new choices are not applied.

## references.updateTocField
Regenerates every table of contents in the document, wherever the caret is, so its entries and page numbers match the headings as they are now. It is unavailable while the document has no table of contents.

## references.footnoteNumbering
Sets how footnotes are numbered. Answer with a format (1, i, I, a, A or *), an optional start, whether numbering is continuous or restarts each section or page, and where the notes go: bottom of the page or beneath the text, as "i 1 section beneath".

## references.endnoteNumbering
Sets how endnotes are numbered. Answer with any of: a format (1, i, I, a, A or *), a start number after the format, continuous, section or page for when numbering restarts, and section-end or document-end for where the notes collect, as "i 1 section section-end".

## section.insert
Puts the paragraph at the caret in a new named section of its own, continuing on the same page. Answer with a name, which must not already be used. Named sections can be jumped to, renamed, protected from editing or hidden.

## section.goTo
Moves the caret to the start of the named section you choose. It is unavailable while the document has no named sections.

## section.rename
Gives the section that holds the caret a new name. It is unavailable when the caret is not in a section.

## section.remove
Removes the mark that opens the section holding the caret, so its text joins the section before it. The text stays.

## section.protect
Protects the section that holds the caret, so its text cannot be edited; run it again to lift protection. Protection is kept in DOCX and ODT files; the section's name and hiding are kept in ODT files only.

## section.hide
Hides the section that holds the caret from the page view and print; run it again to show it. Hidden sections are kept in ODT files, not in DOCX files.

## data.goalSeek
Finds the value of one cell that makes a formula reach a target. Answer with the formula cell, the target value and the cell to change, as "B3, 40, A1"; the cell to change must hold a number, not a formula. It keeps the answer in that cell and Undo puts it back, and it says so when no value reaches the target.

## chart.area
Inserts an area chart of the block of filled cells around the selected cell, each series a filled band under its line. When a chart is already selected it turns that chart into an area chart instead.

## chart.bubble
Inserts a bubble chart: the first column gives the x values, the second the y values and the third the size of each bubble; with no third column the y value is the size. A selected chart becomes a bubble chart instead.

## chart.radar
Inserts a radar chart, each series drawn as a closed line around spokes, one spoke per category. Values are scaled to the largest one and negative values draw as zero. A selected chart becomes a radar chart instead.

## chart.histogram
Inserts a histogram of the first column of numbers in the selection, counting how many fall in each of up to 25 equal ranges (about the square root of the count). A selected chart becomes a histogram instead. The file keeps it as a column chart of the values, which another program shows unbinned.

## chart.combo
Inserts a combo chart: the last series is drawn as a line on a second axis and every other series as columns, for comparing amounts with a trend. With a single series it is plain columns. A selected chart becomes a combo chart instead.

## sparkline.line
Draws a small line chart inside the selected cell. Answer with the values to plot, as "A1:D1".

## sparkline.column
Draws small columns inside the selected cell, one per value. Answer with the values to plot, as "A1:D1".

## sparkline.winLoss
Draws a win/loss sparkline in the selected cell: an up bar for each positive value, a down bar for each negative one. Answer with the values, as "A1:D1".

## sparkline.remove
Removes the sparkline from the selected cell, leaving its value. It is unavailable when the selected cell has no sparkline.

## view.organize
Opens or closes the Organize pane of the inspector: sort the sheet or the selected rows, show only rows like the selected cell or show all rows, remove duplicate rows and split text to columns.

## view.sheet
Opens or closes the Sheet pane of the inspector: the sheet's name, tab color, whether it is protected, gridlines and formulas, and freezing rows or columns at the cell.
