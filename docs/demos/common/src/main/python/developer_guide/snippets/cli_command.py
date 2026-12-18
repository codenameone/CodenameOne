# Python twin of cli-command: a command-line tool for the Python backend.
import argparse


# tag::cli-command[]
def build_parser():
    parser = argparse.ArgumentParser(prog="greet", description="Prints a greeting.")
    parser.add_argument("-c", "--count", type=int, default=1, help="How many times.")
    parser.add_argument("-l", "--loud", action="store_true", help="Shout it.")
    parser.add_argument("name", metavar="<name>", help="Who to greet.")
    parser.add_argument("--version", action="version", version="greet 1.0")
    return parser


def main(argv=None):
    args = build_parser().parse_args(argv)
    line = "HELLO, " + args.name + "!" if args.loud else "Hello, " + args.name
    for _ in range(args.count):
        print(line)
    return 0
# end::cli-command[]
