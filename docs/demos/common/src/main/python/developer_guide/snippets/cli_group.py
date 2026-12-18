# Python twin of cli-group: a command with subcommands.
import argparse
import os


# tag::cli-group[]
def build_parser():
    parser = argparse.ArgumentParser(prog="notes", description="Keeps notes in a file.")
    parser.add_argument("--version", action="version", version="notes 1.0")
    parser.add_argument("-f", "--file", metavar="<file>",
                        default=os.environ.get("NOTES_FILE", "notes.txt"),
                        help="Where the notes live.")
    commands = parser.add_subparsers(dest="command")

    add = commands.add_parser("add", help="Adds a note.")
    add.add_argument("--tag", dest="tags", type=lambda s: s.split(","),
                     help="Tags, comma separated.")
    add.add_argument("words", metavar="<text>", nargs="+", help="The words of the note.")

    show = commands.add_parser("show", aliases=["ls"], help="Lists the notes.")
    show.add_argument("--sort", choices=["NEWEST", "OLDEST"], default="NEWEST",
                      help="NEWEST or OLDEST.")
    return parser


def main(argv=None):
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.command == "add":
        print("adding to " + args.file + ": " + " ".join(args.words))
    elif args.command == "show":
        print("notes show sorted " + args.sort)
    else:
        parser.print_help()
    return 0
# end::cli-group[]
