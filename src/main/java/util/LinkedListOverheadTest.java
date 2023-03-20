package util;
import java.util.LinkedList;

public class LinkedListOverheadTest {

    public static void main(String[] args) {
        int numElements = 1000000;

        LinkedList<Object> list = new LinkedList<>();
        for (int i = 0; i < numElements; i++) {
            list.add(new Object());
        }

        long totalMemory = Runtime.getRuntime().totalMemory();
        long freeMemory = Runtime.getRuntime().freeMemory();
        long usedMemory = totalMemory - freeMemory;
        long elementSize = usedMemory / numElements;

        System.out.println("Total memory usage: " + usedMemory);
        System.out.println("Number of elements: " + numElements);
        System.out.println("Element size: " + elementSize);
    }
}