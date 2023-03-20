package util;
import java.util.LinkedList;

public class LinkedListOverheadTest {

    public static void main(String[] args) {
        

        long totalMemory = Runtime.getRuntime().totalMemory();
        long freeMemoryBefore = Runtime.getRuntime().freeMemory();
        
        LinkedList<Object> list = new LinkedList<>();
        for (int i = 0; i < 1000000; i++) {
            list.add(null);
        }

        long freeMemoryAfter = Runtime.getRuntime().freeMemory();
        long usedMemory = freeMemoryBefore - freeMemoryAfter;
        System.out.println("freeMemory: " + usedMemory);

        long elementSize = usedMemory / 1000000;

        System.out.println("Total memory usage: " + usedMemory);
        System.out.println("Number of elements: " + usedMemory);
        System.out.println("Element size: " + elementSize);
    }
}