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

# exp4
- duration_list=(120000) # ms
- wa_list=(7 5 3) # sec
- ws_list=(30 13) # sec 
- rate_list=(10000 8000 6000 3000 1000) # t/s
- pane_list=("pane" "nopane")

# exp5
- duration_list=(300000) # ms
- wa_list=(120 180 420) # sec
- ws_list=(480 1200) # sec 
- rate_list=(5000 10000 50000 100000 200000) # t/s
- pane_list=("nopane" "pane")

# exp6 
- didn't run this, (for normal case) since the 'stimulus' is the time of the latest tuple in the same sliding window, which makes the normal case has a lot of advantages in terms of calculating latency; (for pane-based case) while the 'stimulus' is that of the latest tuple in the same pane, which will have the worse 'stimulus' value when getting the latency for each sliding window!
1. rewrite almost all the logics of pane and sliding windows (1f76d12)
2. avoid IllegalArgumentException (28bac85)
3. settings
    - duration_list=(300000) # ms
    - wa_list=(120 180 420) # sec 2,3,7 min
    - ws_list=(480 1200) # sec 4,20 min
    - rate_list=(5000 10000 20000 33000 50000) # t/s
    - pane_list=("nopane" "pane")

# exp7 (change the logic)
1. once the pane has passed, then return the aggregted results of this pane to the downward operators, to make sure each key is just processed only once by the aggregate, which fits the principle of the pane-based case.
2. settings
- duration_list=(60000) # ms, 1min
- wa_list=(60 180 420) # sec 1,3,7 min
- ws_list=(1480 1200) # sec 4,20 min
- wa_list=(3 5 7) # sec
- ws_list=(13 30) # sec
- rate_list=(5000 10000 20000 33000 50000) # t/s
- pane_list=("nopane" "pane")
  
## exp7-1
- duration_list=(300000) #ms, 5min
- wa_list=(3 5 7) # sec
- ws_list=(13 30) # sec 
- rate_list=(5000 10000 20000 33000 50000) # t/s
- pane_list=("nopane" "pane")

# exp8 (change the logic)
1. the pane-based is working now I think (6a7b795)
   - aggregate the result for each key in each pane;
   - merge the counts for the aggregateion with the same key but in different panes for each sliding window;
2. settings
- duration_list=(60000) # ms
- wa_list=(3 5 7) # sec
- ws_list=(13 30) # sec 
- wa_list=(60 180 420) # sec 1,3,7 min
- ws_list=(480 1200) # sec 4,20 min
- rate_list=(5000 10000 20000 25000 40000) # t/s
- pane_list=("pane" "nopane")

## exp8-1
1. settings
- duration_list=(300000) # ms, 5min
- wa_list=(3 5 7) # sec
- ws_list=(13 30) # sec 
- wa_list=(60 180 420) # sec 1,3,7 min
- ws_list=(480 1200) # sec 4,20 min
- rate_list=(5000 10000 20000 25000 40000) # t/s
- pane_list=("pane" "nopane")

## exp8-2
1. since the car report data every 30 seconds in Linear Road usecase, the results will be no difference if ws < 30s
- duration_list=(300000) # ms, 5min
- wa_list=(7 13 20) # sec
- ws_list=(30 60) # sec
- nanoSleep_list=(200000 100000 50000 40000 25000) # rate=(5000 10000 20000 25000 40000) # t/s
- pane_list=("nopane" "pane")


# exp9
1. change the wa/ws during the running and each wa/ws runs for a same specific interval/time
2. settings
    - duration_list=(60000) # ms
    - interval=(10000) #ms
    - wa_list=(3 5 7) # sec
    - ws_list=(13 30) # sec
    - wa_list=(60 180 420) # sec 1,3,7 min
    - ws_list=(480 1200) # sec 4,20 min
    - rate_list=(5000 10000 20000 25000 40000) # t/s

## exp9-1
1. settings
- duration_list=(360000) # ms 6min
- interval=(60000) # ms 1min
- wa_list=(3 5 7) # sec
- ws_list=(13 30) # sec
- wa_list=(60 180 420) # sec 1,3,7 min
- ws_list=(480 1200) # sec 4,20 min
- rate_list=(5000 10000 20000 25000 40000) # t/s
  
# exp10
1. rewind to the beginning for reading tuples once reaching the end of file
   - maybe only for the FIXEDRATE, since the injection rate is not related to the event time;
   - (REALRATE) `result.getTimestamp()` may be less than the previous ts, causing the error for the system because of the ts is backward?
2. change the interval of changing wa/ws combo to event time not wallclock time
   - update the `latestEventTime` once the tuple reaching and being processed by the sink
   - the ts for several tuples from the same window has the same ts, so the increase in event time is not continuou. But the condition triggering the update of wa/ws is `latestEventTime >= lastEventTime + 100`, which means it may not be strict to change the wa/ws combo every in `interval` ms, since the `currentEventTime` is not incremented by 1 each time.
3. settings
   - duration_list=(360000) # ms - 6min
   - interval=(30000) # ms
   - wa_list=(7 13 20) # sec
   - ws_list=(30 60) # sec
   - wa_list=(60 180 420) # sec 1,3,7 min
   - ws_list=(480 1200) # sec 4,20 min
   - nanoSleep_list=(200000 100000 50000 40000 25000) # rate=(5000 10000 20000 25000 40000) # t/s