// uniform distribution generator
package usecases.synthetic;

import java.io.FileWriter;
import java.io.IOException;
import java.util.Random;

public class DataGenerator {
    private final Random random = new Random();

    private final int totalTuples;
    private final int tuplesPerSecond;
    private final int keyMin;
    private final int keyMax;


    public DataGenerator(int totalTuples, int tuplesPerSecond, int keyMin, int keyMax) {
        this.totalTuples = totalTuples;
        this.tuplesPerSecond = tuplesPerSecond;
        this.keyMin = keyMin;
        this.keyMax = keyMax;
    }

    public void generate(String filePath) {
        int count = 0;
        long start = System.currentTimeMillis();

        try (FileWriter writer = new FileWriter(filePath)) {
            while (count < totalTuples) {
                // generate a single tuple
                long timestamp = count * 1000L / tuplesPerSecond;
                int key = keyMin + random.nextInt(keyMax - keyMin + 1);
                int value = random.nextInt();

                writer.write("0," + timestamp + "," + key + "," + value + "\n");
                count ++;

                // control rate: make sure 1000 t/s
                long elapsed = System.currentTimeMillis() - start;
                long expected = count * 1000L / tuplesPerSecond;
                if (expected > elapsed) {
                    Thread.sleep(expected - elapsed);
                }
            }
            System.out.println("generated " + totalTuples + " tuples");
        } catch (IOException | InterruptedException e) {
            e.printStackTrace();
        }
    }

    public static void main(String[] args) {
        DataGenerator generator = new DataGenerator(
            480000,
            1000,
            200,1200);
        generator.generate("synthetic.csv");
    }
}




// package usecases.synthetic;

// import java.io.FileWriter;
// import java.io.IOException;
// import java.util.Random;

// public class DataGenerator {
//     private final Random random = new Random();

//     private final int totalTuples;
//     private final int tuplesPerSecond;
//     private final int meanMin;
//     private final int meanMax;
//     private final int varianceMin;
//     private final int varianceMax;
//     private final int distributionMinMills;
//     private final int distributionMaxMills;

//     public DataGenerator(int totalTuples, int tuplesPerSecond, int meanMin, int meanMax, int varianceMin, int varianceMax, int distributionMinMills, int distributionMaxMills) {
//         this.totalTuples = totalTuples;
//         this.tuplesPerSecond = tuplesPerSecond;
//         this.meanMin = meanMin;
//         this.meanMax = meanMax;
//         this.varianceMin = varianceMin;
//         this.varianceMax = varianceMax;
//         this.distributionMinMills = distributionMinMills;
//         this.distributionMaxMills = distributionMaxMills;
//     }

//     public void generate(String filePath) {
//         int currentMean = meanMin + random.nextInt(meanMax - meanMin + 1);
//         int currentVariance = varianceMin + random.nextInt(varianceMax + varianceMin + 1);
//         long nextDistributionChangeTime = System.currentTimeMillis() + getNextChangeInterval();

//         int count = 0;
//         long start = System.currentTimeMillis();

//         try (FileWriter writer = new FileWriter(filePath)) {
//             while (count < totalTuples) {
//                 long now = System.currentTimeMillis();
//                 // update key distribution if needed
//                 if (now >= nextDistributionChangeTime) {
//                     currentMean = meanMin + random.nextInt(meanMax - meanMin + 1);
//                     currentVariance = varianceMin + random.nextInt(varianceMax - varianceMin + 1);
//                     nextDistributionChangeTime = now + getNextChangeInterval();
//                 }
//                 // generate a single tuple
//                 long timestamp = count * 1000L / tuplesPerSecond;
//                 int key = (int) (currentMean + random.nextGaussian() * currentVariance);
//                 int value = random.nextInt();

//                 writer.write("0," + timestamp + "," + key + "," + value + "\n");
//                 count ++;

//                 // control rate: make sure 1000 t/s
//                 long elapsed = System.currentTimeMillis() - start;
//                 long expected = count * 1000L / tuplesPerSecond;
//                 if (expected > elapsed) {
//                     Thread.sleep(expected - elapsed);
//                 }
//             }
//             System.out.println("generated " + totalTuples + " tuples");
//         } catch (IOException | InterruptedException e) {
//             e.printStackTrace();
//         }
//     }

//     private int getNextChangeInterval() {
//         return distributionMaxMills + random.nextInt(distributionMaxMills - distributionMinMills + 1);
//     }
//     public static void main(String[] args) {
//         DataGenerator generator = new DataGenerator(
//             480000,
//             1000,
//             50, 5000,
//             10, 100,
//             1000, 2000);
//         generator.generate("synthetic.csv");
//     }
// }
