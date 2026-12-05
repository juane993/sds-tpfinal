package ihateu;

public class Constants {
    public static int roundAboutCells = 100;
    public static int roundAboutRows = 2;
    public static int roundAboutArmsLenght = 5; //technically 4, the last position is used to clear cars from simulation
    public static int dt = 1;
    public static int nSpawnsAndExits = 4;

    public static int roundAboutStartYCoordinate = 1;


    //TODO maybe optimize with % idk
    public static int loopIfNeededX(int x){
        int ret = x;
        if(x>=roundAboutCells)
        {
            ret = x-roundAboutCells;
        }
        else if(x < 0)
        {
            ret = x+roundAboutCells;
        }
        return ret;
    }
}
