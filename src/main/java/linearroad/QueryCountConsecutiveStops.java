package linearroad;

import java.io.File;

import common.util.Util;
import component.operator.Operator;
import component.sink.Sink;
import component.source.Source;
import query.Query;

public class QueryCountConsecutiveStops {

    public static void main(String[] args) {
        final String reportFolder = args[0];
        final String inputFile = args[1];
        final String outputFile = reportFolder + File.separator + "temp.csv";

        Query q = new Query();

        Source<String> i1 = q.addTextFileSource("I1", inputFile);

        Operator<String, TupleInput> inputReader = q.addMapOperator(
                "map",
                TupleInput::fromReading);

        Operator<TupleInput, TupleCarStops> agg = q.addTimeAggregateOperator("agg", 60L*60L*4L, 60L*10L, new WindowCountStops());
        
        Sink<TupleCarStops> o1 = q.addTextFileSink("o1", outputFile, true);

        q.connect(i1, inputReader)
                .connect(inputReader, agg)
                .connect(agg, o1);

        q.activate();
        Util.sleep(120000);
        q.deActivate();
    }

}
