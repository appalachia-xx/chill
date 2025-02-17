# exp1
- repetition_list=(1 2)
- duration_list=(600000) # ms
- wa_list=(20 60 100) # [20, 100, 40] sec
- ws_list=(10800 7200) # [2, 3, 1] h 
- rate_list=(200000 100000 50000 40000 25000) # t/s

## exp1-1
- repetition_list=(1)
- duration_list=(600000) # ms
- wa_list=(20 60 100) # [20, 100, 40] sec
- ws_list=(10800 3600) # [1, 3, 2] h 
- rate_list=(200000 100000 50000 40000 25000) # t/s

## exp1-2
- repetition_list=(1)
- duration_list=(600000) # ms
- wa_list=(20 60 100) # [20, 100, 40] sec
- ws_list=(10800 3600) # [1, 3, 2] h 
- rate_list=(40000 25000 20000 10000 5000) # t/s

## exp1-3
- repetition_list=(1)
- duration_list=(600000) # ms
- wa_list=(20 60 100) # [20, 100, 40] sec
- ws_list=(10800 3600) # [1, 3, 2] h 
- rate_list=(15000 10000 8000 5000 2000) # t/s

## exp1-4
- repetition_list=(1)
- duration_list=(600000) # ms
- wa_list=(20 60 100) # [20, 100, 40] sec
- ws_list=(10800 3600) # [1, 3, 2] h 
- rate_list=(10000 8000 5000 2500 1000) # t/s

# exp2 (added pane)
- premise --> ws % wa == 0
- repetition_list=(1)
- duration_list=(5000) # ms
- wa_list=(20 60 100) # [20, 100, 40] sec
- ws_list=(10800 3600) # [1, 3, 2] h 
- rate_list=(1000 2500 5000 5000 8000 10000) # t/s
- pane_list=("pane" "nopane")

# exp3
- general cases --> arbitary combinations of ws and wa
- repetition_list=(1)
- duration_list=(5000) # ms
- wa_list=(22 14 8) # [20, 100, 40] sec
- ws_list=(60 30) # [1, 3, 2] h 
- rate_list=(1000 2500 5000 5000 8000 10000) # t/s
- pane_list=("nopane" "pane")