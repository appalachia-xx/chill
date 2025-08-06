def sum(filepath, row_index, delimiter=','):
    total = 0.0
    with open(filepath, 'r') as f:
        for i, line in enumerate(f):
            if i >= row_index:
                break
            parts = line.strip().split(delimiter)
            if len(parts) < 2:
                continue 
            try:
                total += float(parts[1])
            except ValueError:
                continue  
    return total


filepath = '/home/jingyu/chill/data/output/synthetic/sorted/_/sw/120000/3/13/flowControl/1/injectionrate.rate.csv'
row_index = 63             
result = sum(filepath, row_index)
print(f"sum before row {row_index}: {result}")
