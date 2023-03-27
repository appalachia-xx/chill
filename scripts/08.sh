mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="-s /home/vincenzo/woost/data/output/nocompression/ -i /home/vincenzo/woost/data/input/input.txt -l 11700000 -wa 60 -ws 10800 -t REALRATE"
mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="-s /home/vincenzo/woost/data/output/fakecompression_1200/ -i /home/vincenzo/woost/data/input/input.txt -l 11700000 -wa 60 -ws 10800 -c true -d 1200 -t REALRATE"
mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="-s /home/vincenzo/woost/data/output/fakecompression_600/ -i /home/vincenzo/woost/data/input/input.txt -l 11700000 -wa 60 -ws 10800 -c true -d 600 -t REALRATE"
mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="-s /home/vincenzo/woost/data/output/fakecompression_60/ -i /home/vincenzo/woost/data/input/input.txt -l 11700000 -wa 60 -ws 10800 -c true -d 60 -t REALRATE"
mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="-s /home/vincenzo/woost/data/output/fakecompression_0/ -i /home/vincenzo/woost/data/input/input.txt -l 11700000 -wa 60 -ws 10800 -c true -d 0 -t REALRATE"

