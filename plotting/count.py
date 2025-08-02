def count(path):
    with open(path, "r") as f:
        count = 0
        for l in f.readlines():
            ts, c = l.split(",")
            count += int(c)
        return count

confs = ["3/"+str(i) for i in [13,30]]
reps = 5
reprange = range(1,reps+1)

for conf in confs:
    print(f"Config = {conf}")
    nopane = "data/output/synthetic/sorted/_/nopane/40000/"+conf+"/maxSpeed/"
    pane = "data/output/synthetic/sorted/preliminary/pane/40000/"+conf+"/maxSpeed/"

    try:
        panecounts = [count(pane + str(i) + "/injectionrate.rate.csv") for i in reprange]
        print(f"Pane: {panecounts}, avg = {float(sum(panecounts))/len(panecounts)}")
    except FileNotFoundError as e:
        print("pane case not found", e)

    try:
        nopanecounts = [count(nopane + str(i) + "/injectionrate.rate.csv") for i in reprange]
        print(f"No Pane: {nopanecounts}, avg = {float(sum(nopanecounts))/len(nopanecounts)}")
    except FileNotFoundError as e:
        print("no pane case not found", e)
