# Python twin of cli-converter: a type conversion for a command-line option.
import argparse


# tag::cli-converter[]
def parse_range(value):
    # Turns "8000-8010" into a range; anything it raises becomes a usage error.
    dash = value.find("-")
    try:
        if dash < 0:
            port = int(value)
            return (port, port)
        return (int(value[:dash]), int(value[dash + 1:]))
    except ValueError:
        raise argparse.ArgumentTypeError("not a port or a range: " + value)


def build_parser():
    parser = argparse.ArgumentParser(prog="listen", description="Opens a port range.")
    parser.add_argument("--ports", type=parse_range, required=True,
                        help="A port, or a range such as 8000-8010.")
    return parser


def main(argv=None):
    args = build_parser().parse_args(argv)
    first, last = args.ports
    print("ports " + str(first) + " to " + str(last))
    return 0
# end::cli-converter[]
