# frozen_string_literal: true
#
# The Python edition of the developer guide, from the same source as the Java
# one. Load it with `-r ./scripts/developer-guide/python_twins.rb -a lang-python`
# (asciidoctor, asciidoctor-pdf) or `require_relative` it before
# Asciidoctor.load_file (the website's chapter generator). Without the
# lang-python attribute it does nothing, so the Java guide is unchanged.
#
# Every Java snippet in the guide is an include of a tagged region:
#
#   [source,java]
#   ----
#   include::../demos/common/src/main/java/.../FooSnippet.java[tag=foo-java-001,indent=0]
#   ----
#
# Its Python twin is the same tag in
# docs/demos/common/src/main/python/developer_guide/snippets/<tag>.py, with
# dashes as underscores in the file name:
#
#   # tag::foo-java-001[]
#   form = Form("Hello", BoxLayout.y())
#   # end::foo-java-001[]
#
# When the twin exists, the block shows it, highlighted as Python. When it does
# not, the Java stays and the block's title says "Java", so a Python reader is never
# shown Java code that claims to be Python. scripts/developer-guide/
# python-twin-coverage.py reports which tags still have no twin.

require 'asciidoctor'
require 'asciidoctor/extensions'

module Cn1PythonTwins
  ROOT = File.expand_path('../..', __dir__)
  SNIPPETS = File.join(ROOT, 'docs/demos/common/src/main/python/developer_guide/snippets')
  MARKER = '#cn1-python-twin'
  JAVA_INCLUDE = /\.java\z/

  def self.twin_path(tag)
    File.join(SNIPPETS, tag.tr('-', '_') + '.py')
  end

  # The lines of one tagged region, without nested tag markers, dedented.
  def self.region(path, tag)
    lines, inside = [], false
    File.readlines(path, chomp: true).each do |line|
      if line =~ /#\s*tag::#{Regexp.escape(tag)}\[\]/
        inside = true
      elsif line =~ /#\s*end::#{Regexp.escape(tag)}\[\]/
        break
      elsif inside && line !~ /#\s*(tag|end)::[^\[]+\[\]/
        lines << line
      end
    end
    return nil if lines.empty?
    indent = lines.reject { |l| l.strip.empty? }.map { |l| l[/\A */].size }.min || 0
    lines.map { |l| l[indent..] || '' }
  end

  class Include < Asciidoctor::Extensions::IncludeProcessor
    def handles?(target)
      target.match?(JAVA_INCLUDE)
    end

    def process(doc, reader, target, attributes)
      tag = attributes['tag']
      twin = tag && Cn1PythonTwins.twin_path(tag)
      body = twin && File.exist?(twin) && Cn1PythonTwins.region(twin, tag)
      if body
        reader.push_include([MARKER] + body, twin, target, 1, attributes)
      else
        # Not ported yet: the Java region itself, resolved as asciidoctor would.
        path = File.expand_path(target, reader.dir)
        java = File.exist?(path) && tag ? java_region(path, tag) : nil
        reader.push_include(java || File.readlines(path, chomp: true), path, target, 1, attributes)
      end
    end

    def java_region(path, tag)
      lines, inside = [], false
      File.readlines(path, chomp: true).each do |line|
        if line.include?("tag::#{tag}[]")
          inside = true
        elsif line.include?("end::#{tag}[]")
          break
        elsif inside && line !~ %r{//\s*(tag|end)::[^\[]+\[\]}
          lines << line
        end
      end
      return nil if lines.empty?
      indent = lines.reject { |l| l.strip.empty? }.map { |l| l[/\A */].size }.min || 0
      lines.map { |l| l[indent..] || '' }
    end
  end

  class Relabel < Asciidoctor::Extensions::Treeprocessor
    def process(document)
      document.find_by(context: :listing) { |b| b.style == 'source' }.each do |block|
        if block.lines.first == MARKER
          block.lines.shift
          block.set_attr('language', 'python')
        elsif block.attr('language') == 'java'
          block.title = block.title? ? "Java: #{block.title}" : 'Java'
        end
      end
      nil
    end
  end

  # A cross reference to a section only the Java edition has (the backend,
  # Maven, the GUI builder) would render as a dangling [id]. It becomes the
  # section's title, saying where it is, instead of a link to nowhere.
  class JavaOnlyXrefs < Asciidoctor::Extensions::Treeprocessor
    XREF = /<<([\w:.\- ]+?)(?:,\s*([^>]*))?>>|xref:([\w:.\-]+)\[([^\]]*)\]/

    def process(document)
      refs = document.catalog[:refs]
      titles = nil
      rewrite = lambda do |text|
        text.gsub(XREF) do |whole|
          id, label = $1 ? [$1, $2] : [$3, $4]
          next whole if refs.key?(id) || id.include?('#') || id.include?('.adoc') ||
                        (document.respond_to?(:resolve_id) && document.resolve_id(id))
          titles ||= Cn1PythonTwins.java_titles(document)
          name = label && !label.strip.empty? ? label.strip : (titles[id] || id.tr('-_', '  ').strip)
          "#{name} (in the Java edition of this guide)"
        end
      end
      document.find_by(traverse_documents: true) { |b| true }.each do |block|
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

  # Section titles of the Java edition, by id: what an excluded section is called.
  def self.java_titles(document)
    java = Asciidoctor.load_file(document.attr('docfile'), safe: :unsafe, parse: true,
                                 attributes: { 'lang-python!' => '' })
    java.catalog[:refs].each_with_object({}) do |(id, node), out|
      out[id] = node.title if node.respond_to?(:title) && node.title
    end
  rescue StandardError
    {}
  end
end

Asciidoctor::Extensions.register do
  if @document.attr?('lang-python')
    include_processor Cn1PythonTwins::Include
    treeprocessor Cn1PythonTwins::Relabel
    treeprocessor Cn1PythonTwins::JavaOnlyXrefs
  end
end
