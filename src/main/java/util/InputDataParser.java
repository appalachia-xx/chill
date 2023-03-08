package util;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

import linearroad.LinearRoadTuple;

public class InputDataParser {
    public static void main(String[] args) {
    
        String inputFile = args[0];
        String outputFile = args[1];
        int xway = Integer.parseInt(args[2]);
        long timestampShift = Long.parseLong(args[3]);

        try (BufferedReader reader = new BufferedReader(new FileReader(inputFile));
                FileWriter writer = new FileWriter(outputFile)) {

            String line;
            while ((line = reader.readLine()) != null) {
                LinearRoadTuple t = LinearRoadTuple.fromReading(line);
                if (t.getType() == 0) {
                    t.setXway(xway);
                    t.setTime(t.getTime()+timestampShift);
                    writer.write(t.toString() + "\n");
                }
            }

        } catch (IOException e) {
            System.out.println("An error occurred while handling the file: " + e.getMessage());
        }
    }
}
