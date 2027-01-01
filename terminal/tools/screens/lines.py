for line in ["sum(n * n for n in range(10))", "[word.title() for word in ['boldly', 'terminal']]"]:
    print(">>> " + line)
    print(repr(eval(line)))
