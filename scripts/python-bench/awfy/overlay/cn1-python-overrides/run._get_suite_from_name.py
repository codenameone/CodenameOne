# The body that replaces AWFY run._get_suite_from_name under strict mode:
# the same module and class the original's __import__/getattr finds.
def _get_suite_from_name(name):
    if name == 'Bounce':
        import bounce
        return bounce.Bounce
    if name == 'CD':
        import cd
        return cd.CD
    if name == 'DeltaBlue':
        import deltablue
        return deltablue.DeltaBlue
    if name == 'Havlak':
        import havlak
        return havlak.Havlak
    if name == 'Json':
        import json
        return json.Json
    if name == 'List':
        import list
        return list.List
    if name == 'Mandelbrot':
        import mandelbrot
        return mandelbrot.Mandelbrot
    if name == 'NBody':
        import nbody
        return nbody.NBody
    if name == 'Permute':
        import permute
        return permute.Permute
    if name == 'Queens':
        import queens
        return queens.Queens
    if name == 'Richards':
        import richards
        return richards.Richards
    if name == 'Sieve':
        import sieve
        return sieve.Sieve
    if name == 'Storage':
        import storage
        return storage.Storage
    if name == 'Towers':
        import towers
        return towers.Towers
    raise ValueError("unknown benchmark " + name)
