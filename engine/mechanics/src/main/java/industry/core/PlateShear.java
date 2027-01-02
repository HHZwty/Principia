package industry.core;

/** Fixed stops, integral blade and zero kerf. The tolerance only absorbs floating point
 * noise in repeated cuts; it is far below one volume unit of supported game stock. */
public final class PlateShear {
    private PlateShear() {}
    static final double EPS = 1e-10;
    static boolean stock(Workpiece input) {
        return input.material()==Workpiece.Material.STEEL && input.width()<=.1 && input.thickness()<=.020;
    }
    public static boolean accepts(Workpiece input, int stopMm) {
        return stock(input) && input.length()+EPS>=stopMm/1000.0 && valid(stopMm);
    }
    static boolean valid(int mm) { return mm==250 || mm==500 || mm==1000; }
    // Simplified equivalent cutting load: cross-section × hot strength × 100 mm crank arm.
    static double torque(Workpiece input) {
        return input.width()*input.thickness()*input.strength()*.1;
    }
}
