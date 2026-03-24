# chill

This is a minimal readme which explains how to recreate graphs in the paper. Notice you might need to install dependencies (liebre, kafka) and also install python packages to create plots Input files available here:
https://drive.google.com/drive/folders/11GumJqI7dgngr7tQvX0uGT47GLyke2GS?usp=sharing

1. get the metrics' values
- Figure 3-4: 
  - change the `duration` to 3240000 in sorted_pane_linearroad.sh and sorted_pane_synthetic.sh
  - keep the group1 and comment out group2 and group3
  - run only commands in scripts/start.sh with `pane`
- Figure 5-6: run scripts/start_example.sh
- Figure 7-8: run scripts/start.sh
  - change the `duration` to 360000 in sorted_pane_linearroad.sh and sorted_pane_synthetic.sh
  - keep group2 and group3 and comment out group1
  - run scripts/start.sh
2. plot the plots shown in the paper
- Figure 3-4: jupyter/plot1.ipynb
- Figure 5-6: jupyter/plot2.ipynb
- Figure 7-8: jupyter/plot3.ipynb