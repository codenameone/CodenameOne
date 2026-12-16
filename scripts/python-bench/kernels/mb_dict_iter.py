# Micro: building an inventory dict and walking it every way a program does --
# keys, values, items, a filtered rebuild -- the shape of aggregation code
# that groups records and then reports on the groups.
from _harness import measure


def work(n):
    stock = {}
    for i in range(n):
        stock["sku%d" % (i % 4000)] = i
    total = 0
    for rnd in range(30):
        for qty in stock.values():
            total += qty & 255
        low = 0
        for sku, qty in stock.items():
            if qty % 7 == rnd % 7:
                low += 1
        longest = 0
        for sku in stock:
            if len(sku) > longest:
                longest = len(sku)
        for sku in stock.keys():
            stock[sku] = stock[sku] + 1
        total += low + longest
    return str(total) + " " + str(len(stock))


measure("mb_dict_iter", work, 40000, 5)
