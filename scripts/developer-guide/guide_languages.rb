# frozen_string_literal: true
#
# One developer guide source, one edition per language in
# docs/developer-guide/languages.json. Every renderer of the guide loads this
# (`-r ./scripts/developer-guide/guide_languages.rb -a cn1-language=<id>` for
# asciidoctor and asciidoctor-pdf, `require_relative` before Asciidoctor.load_file
# for the website generator); without cn1-language the edition is the source
# language's. scripts/developer-guide/render-guide.sh passes the edition's
# attributes from the registry as well.
#
# Nothing in the guide names a language in a conditional. Three things vary:
#
# * A chapter, by an attribute on its include:
#
#     include::Backend.asciidoc[leveloffset=+1,only=jvm]
#
# * Prose, by an open block with the same attribute. The block's delimiters
#   go, its content stays, so it may hold section titles:
#
#     [only=python]
#     --
#     === Installing Codename One
#     ...
#     --
#
#   only= takes language ids and traits (comma separated). Both are resolved
#   before parsing, so a section an edition drops never takes an id, and the
#   two editions' anchors are exactly what each would be on its own.
#
# * Snippets. A source snippet is an include of a tagged region:
#
#     include::../demos/.../FooSnippet.java[tag=foo-java-001,indent=0]
#
#   Its twin in the edition's language is the same tag in the file the
#   registry's snippets entry names. When the twin exists, the block shows it,
#   highlighted for that language; when it does not, the source stays and the
#   block's title names the source language, so a reader is never shown code
#   in one language that claims to be another.
#
# A cross reference to a section this edition dropped becomes the section's
# title, saying which edition has it, instead of a link to nowhere.

require 'asciidoctor'
require 'asciidoctor/extensions'
require 'json'

module Cn1GuideLanguages
  ROOT = File.expand_path('../..', __dir__)
  REGISTRY = File.join(ROOT, 'docs/developer-guide/languages.json')
  MARKER = '#cn1-snippet-twin'
  ONLY_LINE = /\A\[only=([^\]]+)\]\s*\z/
  ADOC = /\.(asciidoc|adoc)\z/

  def self.registry
    @registry ||= JSON.parse(File.read(REGISTRY))
  end

  def self.source
    registry.fetch('source')
  end

  def self.language(id)
    registry.fetch('languages').fetch(id) do
      raise ArgumentError, "cn1-language=#{id} is not in #{REGISTRY}"
    end
  end

  def self.active(document)
    document.attr('cn1-language', source)
  end

  # Every id and trait an only= value may name.
  def self.known_terms
    registry.fetch('languages').flat_map { |id, l| [id] + l.fetch('traits', []) }.uniq
  end

  def self.selected?(only, id)
    terms = only.delete('"').split(',').map(&:strip).reject(&:empty?)
    unknown = terms - known_terms
    raise ArgumentError, "only=#{only} names #{unknown.join(', ')}, which is no language or trait in #{REGISTRY}" unless unknown.empty?
    lang = language(id)
    terms.any? { |t| t == id || lang.fetch('traits', []).include?(t) }
  end

  # The lines an edition renders: [only=...] open blocks it is not selected for
  # are dropped, the delimiters of those it is are removed.
  def self.filter(lines, id)
    out = []
    i = 0
    while i < lines.size
      m = ONLY_LINE.match(lines[i])
      if m && lines[i + 1]&.strip == '--'
        close = ((i + 2)...lines.size).find { |j| lines[j].strip == '--' }
        raise ArgumentError, "[only=#{m[1]}] block opened at line #{i + 1} is never closed" unless close
        if selected?(m[1], id)
          out.concat(lines[(i + 2)...close])
        elsif out.last&.strip == '+'
          # A block attached to a list item with a "+" takes the "+" with it,
          # or the list item would end in a paragraph that reads "+".
          out.pop
        end
        i = close + 1
      elsif m
        raise ArgumentError, "[only=#{m[1]}] at line #{i + 1} must open a -- block: it applies to nothing else"
      else
        out << lines[i]
        i += 1
      end
    end
    out
  end

  def self.region(path, tag, comment)
    lines, inside = [], false
    open_re = /#{Regexp.escape(comment)}\s*tag::#{Regexp.escape(tag)}\[\]/
    close_re = /#{Regexp.escape(comment)}\s*end::#{Regexp.escape(tag)}\[\]/
    any_re = /#{Regexp.escape(comment)}\s*(tag|end)::[^\[]+\[\]/
    File.readlines(path, chomp: true).each do |line|
      if line.match?(open_re)
        inside = true
      elsif line.match?(close_re)
        break
      elsif inside && !line.match?(any_re)
        lines << line
      end
    end
    return nil if lines.empty?
    indent = lines.reject { |l| l.strip.empty? }.map { |l| l[/\A */].size }.min || 0
    lines.map { |l| l[indent..] || '' }
  end

  def self.twin_path(tag, snippets)
    File.join(ROOT, snippets.fetch('dir'), tag.tr('-', '_') + snippets.fetch('extension'))
  end

  # The guide's main file: its own lines are filtered here, its includes by
  # ChapterInclude.
  class Filter < Asciidoctor::Extensions::Preprocessor
    def process(document, reader)
      # The raw lines: read_lines would expand the includes first.
      lines = Cn1GuideLanguages.filter(reader.lines, Cn1GuideLanguages.active(document))
      Asciidoctor::PreprocessorReader.new(document, lines, reader.cursor)
    end
  end

  class ChapterInclude < Asciidoctor::Extensions::IncludeProcessor
    def handles?(target)
      target.match?(ADOC)
    end

    def process(doc, reader, target, attributes)
      only = attributes['only']
      id = Cn1GuideLanguages.active(doc)
      return if only && !Cn1GuideLanguages.selected?(only, id)
      path = File.expand_path(target, reader.dir)
      lines = Cn1GuideLanguages.filter(File.readlines(path, chomp: true), id)
      reader.push_include(lines, path, target, 1, attributes)
    end
  end

  class SnippetInclude < Asciidoctor::Extensions::IncludeProcessor
    def handles?(target)
      # Only source-language includes; the source's own extension is the file's.
      File.extname(target) == SOURCE_EXT
    end

    def process(doc, reader, target, attributes)
      tag = attributes['tag']
      snippets = Cn1GuideLanguages.language(Cn1GuideLanguages.active(doc))['snippets']
      twin = tag && snippets && Cn1GuideLanguages.twin_path(tag, snippets)
      body = twin && File.exist?(twin) && Cn1GuideLanguages.region(twin, tag, snippets.fetch('comment'))
      if body
        reader.push_include(["#{MARKER}:#{snippets.fetch('highlight')}"] + body, twin, target, 1, attributes)
      else
        path = File.expand_path(target, reader.dir)
        source = File.exist?(path) && tag ? Cn1GuideLanguages.region(path, tag, '//') : nil
        reader.push_include(source || File.readlines(path, chomp: true), path, target, 1, attributes)
      end
    end
  end
  SOURCE_EXT = '.java'

  # A block whose twin was included takes the twin's language; one left in the
  # source language says so in its title.
  class Relabel < Asciidoctor::Extensions::Treeprocessor
    def process(document)
      source = Cn1GuideLanguages.language(Cn1GuideLanguages.source)
      document.find_by(context: :listing) { |b| b.style == 'source' }.each do |block|
        if block.lines.first&.start_with?(MARKER + ':')
          block.set_attr('language', block.lines.shift.delete_prefix(MARKER + ':'))
        elsif block.attr('language') == Cn1GuideLanguages.source
          name = source.fetch('name')
          block.title = block.title? ? "#{name}: #{block.title}" : name
        end
      end
      nil
    end
  end

  class DroppedXrefs < Asciidoctor::Extensions::Treeprocessor
    XREF = /<<([\w:.\- ]+?)(?:,\s*([^>]*))?>>|xref:([\w:.\-]+)\[([^\]]*)\]/

    def process(document)
      refs = document.catalog[:refs]
      elsewhere = nil
      rewrite = lambda do |text|
        text.gsub(XREF) do |whole|
          id, label = $1 ? [$1, $2] : [$3, $4]
          next whole if refs.key?(id) || id.include?('#') || id.include?('.adoc') ||
                        (document.respond_to?(:resolve_id) && document.resolve_id(id))
          elsewhere ||= Cn1GuideLanguages.titles_elsewhere(document)
          # A reference by title (<<Configuration and profiles>>) is not an
          # id anywhere; it names a section of the source edition.
          title, edition = elsewhere[id] || [nil, Cn1GuideLanguages.language(Cn1GuideLanguages.source).fetch('name')]
          name = label && !label.strip.empty? ? label.strip : (title || id.tr('-_', '  ').strip)
          "#{name} (in the #{edition} edition of this guide)"
        end
      end
      document.find_by(traverse_documents: true) { |_| true }.each do |block|
        if block.respond_to?(:lines) && block.content_model == :simple && block.lines.any? { |l| l.match?(XREF) }
          block.lines.map! { |l| rewrite.call(l) }
        end
        if (block.context == :list_item || block.context == :table_cell) && block.instance_variable_get(:@text).to_s.match?(XREF)
          block.text = rewrite.call(block.instance_variable_get(:@text))
        end
      end
      nil
    end
  end

  # Section titles by id in every other edition: what a dropped section is
  # called and where it is. The source edition is asked first.
  def self.titles_elsewhere(document)
    active = active(document)
    others = [source] + registry.fetch('languages').keys
    others.uniq.reject { |id| id == active }.each_with_object({}) do |id, out|
      doc = Asciidoctor.load_file(document.attr('docfile'), safe: :unsafe, parse: true,
                                  attributes: { 'cn1-language' => id })
      doc.catalog[:refs].each do |ref, node|
        out[ref] ||= [node.title, language(id).fetch('name')] if node.respond_to?(:title) && node.title
      end
    end
  rescue StandardError
    {}
  end
end

Asciidoctor::Extensions.register do
  preprocessor Cn1GuideLanguages::Filter
  include_processor Cn1GuideLanguages::ChapterInclude
  # The source edition renders its own snippets as they are, and has no
  # dropped section another edition could name.
  if Cn1GuideLanguages.active(@document) != Cn1GuideLanguages.source
    include_processor Cn1GuideLanguages::SnippetInclude
    treeprocessor Cn1GuideLanguages::Relabel
    treeprocessor Cn1GuideLanguages::DroppedXrefs
  end
end
