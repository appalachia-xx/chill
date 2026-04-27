# chill

This is a minimal readme which explains how to recreate graphs in the paper. Notice you might need to install dependencies (liebre, kafka) and also install python packages to create plots.

1. Input files available here:
- Linear Road:
  - https://drive.google.com/drive/folders/11GumJqI7dgngr7tQvX0uGT47GLyke2GS?usp=sharing
- Synthetic:
  - Generate tuples live during execution 
2. Get the metrics' values
- Figure 3-4: run ./scripts/start_pane.sh
- Figure 5-6: run ./scripts/start_example.sh
- Figure 7-8: run ./scripts/start_baseline.sh
3. Plot the plots shown in the paper
- Figure 3-4: jupyter/plot1.ipynb
- Figure 5-6: jupyter/plot2.ipynb
- Figure 7-8: jupyter/plot3.ipynb